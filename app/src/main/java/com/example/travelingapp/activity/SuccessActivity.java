package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DemoReceipt;
import com.example.travelingapp.util.PricingUtil;

import java.io.FileOutputStream;

// Màn "Thanh toán thành công!": hiện mã tham chiếu, lưu biên lai vào Internal Storage
// (xem Chương 5 + DemoLesson5.pdf).
public class SuccessActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_success);
        Anim.pop(findViewById(R.id.imgSuccess));
        int[] rows = {R.id.tvRef, R.id.tvTime, R.id.tvMethod, R.id.tvAmount,
                R.id.btnReceipt, R.id.btnViewBooking, R.id.btnGoHome};
        for (int i = 0; i < rows.length; i++) Anim.riseIn(findViewById(rows[i]), i + 3);
        findViewById(R.id.btnGoHome).setOnClickListener(view -> goHome());
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                goHome();
            }
        });

        int bookingId = getIntent().getIntExtra(BookingDetailsActivity.BOOKING_ID, -1);
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getOwnedBooking(new SessionManager(this).getUserId(), bookingId);
            }
        }, booking -> bind(booking, bookingId), error -> {
            Net.defaultFail(this, error);
            if (error.status != 401) finish();
        });
    }

    private void goHome() {
        startActivity(mainIntent(0));
        finish();
    }

    private Intent mainIntent(int tab) {
        return new Intent(this, MainActivity.class)
                .putExtra(Constants.EXTRA_OPEN_TAB, tab)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
    }

    // Đổ dữ liệu đơn vào màn hình sau khi tải xong
    private void bind(Booking booking, int bookingId) {
        if (booking == null) {
            finish();
            return;
        }
        String ref = booking.refCode;
        double amount = booking.total;

        ((TextView) findViewById(R.id.tvRef)).setText(getString(R.string.success_ref, ref));
        ((TextView) findViewById(R.id.tvTime)).setText(getString(R.string.success_time, booking.createdAt));
        ((TextView) findViewById(R.id.tvMethod)).setText(DemoReceipt.payment(booking));
        ((TextView) findViewById(R.id.tvAmount)).setText(getString(R.string.success_amount, PricingUtil.money(amount)));

        // Biên lai: ghi file .txt (tạo PDF thật nằm ngoài nội dung môn học)
        findViewById(R.id.btnReceipt).setOnClickListener(v -> {
            if (!DemoReceipt.available(booking)) return;
            try (FileOutputStream fos = openFileOutput("receipt_" + Booking.displayId(booking.id) + ".txt", Context.MODE_PRIVATE)) {
                fos.write(DemoReceipt.text(booking).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Toast.makeText(this, getString(R.string.receipt_saved), Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, getString(R.string.receipt_error), Toast.LENGTH_SHORT).show();
            }
        });

        // "Xem đơn đặt": về MainActivity và mở tab Bookings (vị trí 2)
        findViewById(R.id.btnViewBooking).setOnClickListener(v -> {
            startActivities(new Intent[]{mainIntent(2), BookingDetailsActivity.open(this, bookingId)});
            finish();
        });
    }
}
