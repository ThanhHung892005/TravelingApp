package com.example.travelingapp.activity;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.BookingAlerts;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import org.json.JSONObject;

import java.util.Locale;

public class VnpayPaymentActivity extends AppCompatActivity {
    static final String REFERENCE = "paymentReference";
    private static final String OPEN_BROWSER = "openBrowser";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = () -> checkStatus(false);
    private ApiClient api;
    private String reference;
    private String paymentUrl;
    private TextView status;
    private TextView amount;
    private TextView referenceLabel;
    private MaterialButton open;
    private boolean resumed;
    private boolean checking;
    private boolean openOnFirstCheck;
    private int userId;
    private int requestVersion;

    public static Intent open(Context context, String reference, boolean openBrowser) {
        return new Intent(context, VnpayPaymentActivity.class)
                .putExtra(REFERENCE, reference).putExtra(OPEN_BROWSER, openBrowser);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        reference = getIntent().getStringExtra(REFERENCE);
        if (reference == null || reference.isEmpty()) {
            finish();
            return;
        }
        SessionManager session = new SessionManager(this);
        if (!session.isLoggedIn()) {
            signIn();
            return;
        }
        userId = session.getUserId();
        api = new ApiClient(this);
        openOnFirstCheck = state == null ? getIntent().getBooleanExtra(OPEN_BROWSER, false)
                : state.getBoolean(OPEN_BROWSER);
        SpecScreen screen = new SpecScreen(this, getString(R.string.vnpay_title), this::finish);
        status = screen.text(getString(R.string.vnpay_loading), 19, SpecScreen.INK, true);
        screen.body.addView(status);
        amount = screen.text("", 16, SpecScreen.INK, false);
        amount.setPadding(0, screen.dp(12), 0, screen.dp(6));
        screen.body.addView(amount);
        referenceLabel = screen.text(getString(R.string.vnpay_reference, reference), 15, SpecScreen.MUTED, false);
        screen.body.addView(referenceLabel);
        open = screen.action(getString(R.string.vnpay_open), this::openPaymentPage, true);
        open.setVisibility(View.GONE);
        screen.action(getString(R.string.vnpay_check), () -> checkStatus(true), false);
        setContentView(screen.root);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String returnedReference = intent.getStringExtra(REFERENCE);
        if (api == null || returnedReference == null || returnedReference.isEmpty()) return;
        setIntent(intent);
        reference = returnedReference;
        openOnFirstCheck = false;
        paymentUrl = null;
        open.setVisibility(View.GONE);
        status.setText(R.string.vnpay_loading);
        amount.setText("");
        referenceLabel.setText(getString(R.string.vnpay_reference, reference));
        requestVersion++;
        checking = false;
        handler.removeCallbacks(poll);
        checkStatus(false);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (api != null) checkStatus(false);
    }

    @Override protected void onPause() {
        resumed = false;
        handler.removeCallbacks(poll);
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean(OPEN_BROWSER, openOnFirstCheck);
        super.onSaveInstanceState(state);
    }

    private void checkStatus(boolean verifyWithProvider) {
        if (!resumed || checking || isFinishing()) return;
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        handler.removeCallbacks(poll);
        checking = true;
        String requestedReference = reference;
        int version = ++requestVersion;
        Net.run(this, () -> verifyWithProvider ? api.checkVnpayPayment(requestedReference)
                : api.vnpayPayment(requestedReference), result -> {
            if (version != requestVersion) return;
            checking = false;
            if (resumed && new SessionManager(this).getUserId() == userId) showStatus(result);
        }, error -> {
            if (version != requestVersion) return;
            checking = false;
            if (!resumed || new SessionManager(this).getUserId() != userId) return;
            if (error.status == 401) {
                new SessionManager(this).logout();
                signIn();
            }
            else {
                status.setText(error.getMessage());
                if (error.status == 0 || error.status >= 500) scheduleCheck();
            }
        });
    }

    private void signIn() {
        startActivity(new Intent(this, LoginActivity.class).putExtra(REFERENCE, reference)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private void showStatus(JSONObject result) {
        String total = String.format(Locale.forLanguageTag("vi-VN"), "%,d ₫", result.optLong("amountVnd"));
        amount.setText(getString(R.string.vnpay_amount, total));
        paymentUrl = result.isNull("paymentUrl") ? null : result.optString("paymentUrl");
        open.setVisibility(paymentUrl == null ? View.GONE : View.VISIBLE);
        switch (result.optString("status")) {
            case "PAID":
                int bookingId = result.optInt("bookingId");
                if (bookingId <= 0) {
                    status.setText(R.string.vnpay_status_unavailable);
                    return;
                }
                BookingAlerts.show(this, userId, bookingId, "confirmed", "Đã xác nhận đặt chỗ");
                startActivity(new Intent(this, SuccessActivity.class)
                        .putExtra(BookingDetailsActivity.BOOKING_ID, bookingId));
                finish();
                break;
            case "FAILED":
                status.setText(R.string.vnpay_failed);
                break;
            case "EXPIRED":
                status.setText(R.string.vnpay_expired);
                break;
            case "REVIEW":
                status.setText(R.string.vnpay_review);
                break;
            default:
                status.setText(R.string.vnpay_pending);
                if (openOnFirstCheck && paymentUrl != null) {
                    openOnFirstCheck = false;
                    openPaymentPage();
                }
                scheduleCheck();
        }
    }

    private void scheduleCheck() {
        if (resumed) handler.postDelayed(poll, 4000);
    }

    private void openPaymentPage() {
        if (paymentUrl == null) return;
        Uri url = Uri.parse(paymentUrl);
        if (!"https".equals(url.getScheme()) || !"sandbox.vnpayment.vn".equals(url.getHost())) {
            status.setText(R.string.vnpay_browser_error);
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, url));
        } catch (ActivityNotFoundException error) {
            status.setText(R.string.vnpay_browser_error);
        }
    }
}
