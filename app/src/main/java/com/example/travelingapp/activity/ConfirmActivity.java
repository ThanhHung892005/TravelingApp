package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.BookingAlerts;
import com.example.travelingapp.util.CancellationPolicy;
import com.example.travelingapp.util.CheckoutQuote;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.DemoCard;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;

import java.util.Objects;
import java.util.UUID;

public class ConfirmActivity extends AppCompatActivity {
    private static final int REQUEST_PAYMENT = 40;
    private static final int REQUEST_POLICY = 41;
    private ApiClient db;
    private int listingId;
    private Listing listing;
    private String checkIn;
    private String checkOut;
    private int guests;
    private int children;
    private int userId;
    private CheckoutQuote quote;
    private DemoCard payment;
    private DemoCard sessionCard;
    private CountDownTimer holdTimer;
    private AlertDialog qrDialog;     // hộp thoại mã QR đang mở
    private TextView qrTimer;
    private String blocked;           // lý do server không cho đặt (kín, trùng đơn của mình…)
    private boolean policyReviewed;
    private String shownHint = "";   // gợi ý đang hiện ở ô thông báo
    private long holdUntil;
    private String requestKey;
    private CheckoutQuote keyQuote;   // báo giá ứng với requestKey, giữ cả khi mất mạng

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_confirm);
        db = new ApiClient(this);
        userId = new SessionManager(this).getUserId();
        if (userId <= 0) {
            finish();
            return;
        }
        listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);
        children = getIntent().getIntExtra(Constants.EXTRA_CHILDREN, 0);
        holdUntil = Long.MAX_VALUE;   // chưa biết, chờ server trả thời gian giữ chỗ
        requestKey = UUID.randomUUID().toString();
        if (state != null) {
            checkIn = state.getString("checkIn");
            checkOut = state.getString("checkOut");
            guests = state.getInt("guests");
            children = state.getInt("children");
            quote = (CheckoutQuote) state.getSerializable(CheckoutQuote.EXTRA);
            policyReviewed = state.getBoolean("policyReviewed");
            payment = DemoCard.fromId(state.getString("payment"));
            sessionCard = DemoCard.fromId(state.getString("sessionCard"));
            holdUntil = state.getLong("holdUntil");
            requestKey = state.getString("requestKey");
            keyQuote = (CheckoutQuote) state.getSerializable("keyQuote");
            feedback(state.getString("feedback", ""));
        }

        findViewById(R.id.btnBack).setOnClickListener(view -> finish());
        findViewById(R.id.btnEdit).setOnClickListener(view -> startActivityForResult(new Intent(this, SearchActivity.class)
                .putExtra(Constants.EXTRA_CHECK_IN, checkIn).putExtra(Constants.EXTRA_CHECK_OUT, checkOut)
                .putExtra(Constants.EXTRA_GUESTS, guests).putExtra(Constants.EXTRA_CHILDREN, children), Constants.REQ_SEARCH));
        findViewById(R.id.btnPaymentMethod).setOnClickListener(view -> {
            if (quote == null) return;
            startActivityForResult(new Intent(this, PaymentMethodActivity.class)
                    .putExtra(CheckoutQuote.EXTRA, quote)
                    .putExtra(PaymentMethodActivity.METHOD, payment == null ? null : payment.id)
                    .putExtra(PaymentMethodActivity.SESSION_CARD, sessionCard == null ? null : sessionCard.id), REQUEST_PAYMENT);
        });
        findViewById(R.id.btnPolicies).setOnClickListener(view -> {
            Intent policy = quote == null ? StayInformationActivity.open(this, listingId, checkIn, false)
                    : StayInformationActivity.openCheckoutPolicy(this, quote);
            startActivityForResult(policy, REQUEST_POLICY);
        });
        findViewById(R.id.btnBook).setOnClickListener(this::confirm);
    }

    @Override protected void onResume() {
        super.onResume();
        if (db == null || isFinishing()) return;
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        reloadQuote();
    }

    // Tải lại chỗ ở từ server rồi tính lại báo giá (chạy nền, tránh chặn giao diện)
    private void reloadQuote() {
        Net.run(this, () -> db.getListing(listingId), found -> {
            listing = found;
            CheckoutQuote current = CheckoutQuote.from(listing, checkIn, checkOut, guests);
            if (!Objects.equals(quote, current)) {
                if (quote != null || policyReviewed) feedback("Thanh toán đã thay đổi. Hãy xem lại chính sách và tổng tiền.");
                quote = current;
                policyReviewed = false;
                payment = null;
            }
            // Chỉ đổi mã chống đặt trùng khi báo giá thật sự khác lần trước
            if (current != null && !current.equals(keyQuote)) {
                if (keyQuote != null) requestKey = UUID.randomUUID().toString();
                keyQuote = current;
            }
            if (listing == null || CancellationPolicy.forStay(listing) == null) feedback("Cần có chính sách đặt chỗ.");
            showSummary();
            holdDates();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            feedback("Không tải được thanh toán. Quay lại và thử lại.");
            quote = null;
            showSummary();
        });
    }

    private void confirm(View button) {
        if (!button.isEnabled() || isFinishing()) return;
        CheckoutQuote reviewed = quote;
        DemoCard card = payment;
        if (reviewed == null || !policyReviewed || card == null
                || card.expired() || SystemClock.elapsedRealtime() >= holdUntil
                || new SessionManager(this).getUserId() != userId) return;
        if (card == DemoCard.QR) showQr(button, reviewed);
        else pay(button, reviewed, card);
    }

    // Chuyển khoản QR mô phỏng: hiện mã, số tiền, nội dung; khách bấm "đã chuyển" thì mới tạo đơn
    private void showQr(View button, CheckoutQuote reviewed) {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (20 * density);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(pad, pad / 2, pad, 0);
        ImageView qr = new ImageView(this);
        qr.setImageResource(R.drawable.qr_demo);
        qr.setContentDescription("Mã QR demo");
        box.addView(qr, (int) (200 * density), (int) (200 * density));
        TextView info = new TextView(this);
        info.setGravity(Gravity.CENTER);
        info.setTextSize(16);
        info.setText("Số tiền: " + PricingUtil.money(reviewed.total)
                + "\nNội dung: TRAVEL " + reviewed.stayId + " " + reviewed.checkIn
                + "\n\nMã mô phỏng, không chuyển tiền thật.");
        box.addView(info);
        qrTimer = new TextView(this);
        qrTimer.setGravity(Gravity.CENTER);
        qrTimer.setText(((TextView) findViewById(R.id.tvTimer)).getText());
        box.addView(qrTimer);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        qrDialog = new AlertDialog.Builder(this)
                .setTitle("Chuyển khoản QR (demo)")
                .setView(scroll)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Tôi đã chuyển khoản", (dialog, which) -> {
                    // Giá hoặc ngày đổi trong lúc mở hộp thoại thì không thanh toán
                    if (reviewed.equals(quote) && payment == DemoCard.QR
                            && SystemClock.elapsedRealtime() < holdUntil) pay(button, reviewed, DemoCard.QR);
                })
                .show();
    }

    private void pay(View button, CheckoutQuote reviewed, DemoCard card) {
        button.setEnabled(false);
        feedback("Đang xác nhận thanh toán demo…");
        // Server kiểm tra lại giá, chính sách, lịch trống, thẻ rồi mới tạo đơn
        Net.run(this, () -> db.confirmBooking(reviewed, card, true, requestKey, children), bookingId -> {
            BookingAlerts.show(this, userId, bookingId, "confirmed", "Đã xác nhận đặt chỗ");
            startActivity(new Intent(this, SuccessActivity.class)
                    .putExtra(BookingDetailsActivity.BOOKING_ID, bookingId));
            finish();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            if (error.status == ApiClient.PAYMENT_DECLINED) {
                payment = null;
                feedback("Thanh toán demo bị từ chối. Hãy chọn thẻ demo khác.");
                showSummary();
            } else {
                reloadQuote();
                feedback(error.status == 0 ? "Không kết nối được máy chủ. Hãy thử lại."
                        : error.getMessage());
            }
        });
    }

    private void showSummary() {
        TextView pay = findViewById(R.id.btnPaymentMethod);
        pay.setText(payment == null ? "Chọn phương thức thanh toán demo" : payment.label());
        pay.setEnabled(quote != null);
        TextView policy = findViewById(R.id.btnPolicies);
        policy.setText(policyReviewed ? "Đã xem chính sách" : "Xem chính sách huỷ");
        policy.setEnabled(listing != null);
        TextView book = findViewById(R.id.btnBook);
        String action = payment == DemoCard.QR ? "Hiện mã QR" : "Xác nhận đặt chỗ demo";
        book.setText(quote == null ? action : action + " · " + PricingUtil.money(quote.total));
        boolean ready = blocked == null && quote != null && policyReviewed && payment != null && !payment.expired();
        book.setEnabled(ready);
        book.setAlpha(ready ? 1f : 0.5f);   // nút mờ khi chưa đủ điều kiện
        // Gợi ý lý do nút đang khoá (chỉ ghi đè khi ô thông báo trống hoặc đang là gợi ý cũ)
        String hint = "";
        if (quote != null && payment == null) hint = "Chọn hình thức thanh toán để tiếp tục.";
        else if (quote != null && !policyReviewed) hint = "Xem chính sách huỷ để tiếp tục.";
        else if (payment != null && payment.expired()) hint = "Thẻ đã hết hạn, hãy chọn thẻ khác.";
        TextView fb = findViewById(R.id.checkoutFeedback);
        CharSequence current = fb.getText();
        if (blocked != null) hint = blocked;
        if (blocked != null || current.length() == 0 || current.toString().equals(shownHint)) fb.setText(hint);
        shownHint = hint;
        if (listing != null) {
            ((TextView) findViewById(R.id.tvName)).setText(getString(R.string.confirm_name_price, listing.name, PricingUtil.money(listing.price)));
            if (listing.image != null) com.example.travelingapp.util.Images.show(findViewById(R.id.imgThumb), listing.image);
        }
        ((TextView) findViewById(R.id.tvTrip)).setText(DateUtil.stayDates(checkIn, checkOut) + " · " + guests + " khách");
        ((TextView) findViewById(R.id.tvPriceDetail)).setText(quote == null ? "Không có báo giá"
                : PricingUtil.money(quote.nightlyRate) + " × " + quote.nights + " đêm · " + PricingUtil.money(quote.roomTotal)
                + "\nPhí dịch vụ (" + Constants.FEE_PERCENT + "%) · " + PricingUtil.money(quote.fee) + "\nThuế demo · " + PricingUtil.money(0)
                + "\nTổng · " + PricingUtil.money(quote.total));
    }

    private void feedback(String text) {
        ((TextView) findViewById(R.id.checkoutFeedback)).setText(text);
    }

    // Giữ chỗ ở server để người khác không đặt mất trong lúc đang thanh toán
    private void holdDates() {
        if (quote == null) return;
        String in = checkIn, out = checkOut;
        Net.run(this, () -> db.holdDates(listingId, in, out), seconds -> {
            blocked = null;
            showSummary();
            holdUntil = SystemClock.elapsedRealtime() + seconds * 1000L;
            startHoldTimer();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            if (holdTimer != null) holdTimer.cancel();
            holdUntil = Long.MAX_VALUE;   // server vẫn kiểm tra lại khi bấm đặt
            ((TextView) findViewById(R.id.tvTimer)).setText("Chưa giữ được chỗ");
            // Mất mạng (0) thì vẫn cho bấm lại; server từ chối thì khoá nút ngay
            blocked = error.status == 0 ? null : error.getMessage();
            if (blocked == null) feedback(error.getMessage());
            showSummary();
        });
    }

    private void startHoldTimer() {
        if (holdTimer != null) holdTimer.cancel();
        TextView timer = findViewById(R.id.tvTimer);
        holdTimer = new CountDownTimer(Math.max(1, holdUntil - SystemClock.elapsedRealtime()), 1000) {
            @Override public void onTick(long left) {
                timer.setText(getString(R.string.hold_remaining, left / 60000, (left / 1000) % 60));
                if (qrDialog != null && qrDialog.isShowing()) qrTimer.setText(timer.getText());
            }
            @Override public void onFinish() {
                Toast.makeText(ConfirmActivity.this, getString(R.string.hold_expired), Toast.LENGTH_SHORT).show();
                finish();
            }
        }.start();
    }

    @Override protected void onActivityResult(int request, int resultCode, Intent data) {
        super.onActivityResult(request, resultCode, data);
        if (resultCode != RESULT_OK || data == null || db == null) return;
        if (request == REQUEST_POLICY || request == REQUEST_PAYMENT) {
            reloadQuote();
            CheckoutQuote reviewed = (CheckoutQuote) data.getSerializableExtra(CheckoutQuote.EXTRA);
            if (quote == null || !quote.equals(reviewed)) return;
            if (request == REQUEST_POLICY) {
                policyReviewed = true;
            } else {
                DemoCard selected = DemoCard.fromId(data.getStringExtra(PaymentMethodActivity.METHOD));
                if (selected == null || selected.expired()) return;
                if (selected != DemoCard.QR) sessionCard = selected;
                payment = selected;
            }
            feedback("");
            showSummary();
            return;
        }
        if (request != Constants.REQ_SEARCH) return;
        String newIn = data.getStringExtra(Constants.EXTRA_CHECK_IN);
        String newOut = data.getStringExtra(Constants.EXTRA_CHECK_OUT);
        int newGuests = data.getIntExtra(Constants.EXTRA_GUESTS, guests);
        if (listing == null || newIn == null || newOut == null || DateUtil.nights(newIn, newOut) <= 0
                || newIn.compareTo(DateUtil.addDays(0)) < 0) {
            feedback("Chọn ngày nhận và trả phòng hợp lệ.");
            return;
        }
        int newChildren = data.getIntExtra(Constants.EXTRA_CHILDREN, 0);
        if (newGuests - newChildren > listing.maxAdults) {
            feedback("Tối đa " + listing.maxAdults + " người lớn");
            return;
        }
        if (newGuests < 1 || newGuests > listing.guestsMax) {
            feedback(getString(R.string.err_max_guests, listing.guestsMax));
            return;
        }
        Net.run(this, () -> db.isAvailable(listingId, newIn, newOut), free -> {
            if (!free) {
                feedback("Các ngày này không còn trống.");
                return;
            }
            checkIn = newIn;
            checkOut = newOut;
            guests = newGuests;
            children = newChildren;
            reloadQuote();
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("checkIn", checkIn);
        state.putString("checkOut", checkOut);
        state.putInt("guests", guests);
        state.putInt("children", children);
        state.putSerializable(CheckoutQuote.EXTRA, quote);
        state.putBoolean("policyReviewed", policyReviewed);
        state.putString("payment", payment == null ? null : payment.id);
        state.putString("sessionCard", sessionCard == null ? null : sessionCard.id);
        state.putLong("holdUntil", holdUntil);
        state.putString("requestKey", requestKey);
        state.putSerializable("keyQuote", keyQuote);
        state.putString("feedback", ((TextView) findViewById(R.id.checkoutFeedback)).getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (holdTimer != null) holdTimer.cancel();
        if (qrDialog != null) qrDialog.dismiss();
        if (isFinishing() && db != null) {   // rời màn thanh toán thì trả chỗ đang giữ
            ApiClient api = db;
            new Thread(() -> {
                try {
                    api.releaseHold();
                } catch (RuntimeException ignored) {
                    // Mất mạng: server tự bỏ giữ chỗ sau 10 phút
                }
            }).start();
        }
        super.onDestroy();
    }
}
