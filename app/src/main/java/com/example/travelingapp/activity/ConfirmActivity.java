package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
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
    private AlertDialog qrDialog;     // hộp thoại mã QR đang mở
    private String blocked;           // lý do server không cho đặt (kín, trùng đơn của mình…)
    private String shownHint = "";   // gợi ý đang hiện ở ô thông báo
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
        requestKey = UUID.randomUUID().toString();
        if (state != null) {
            checkIn = state.getString("checkIn");
            checkOut = state.getString("checkOut");
            guests = state.getInt("guests");
            children = state.getInt("children");
            quote = (CheckoutQuote) state.getSerializable(CheckoutQuote.EXTRA);
            payment = DemoCard.fromId(state.getString("payment"));
            requestKey = state.getString("requestKey");
            keyQuote = (CheckoutQuote) state.getSerializable("keyQuote");
            feedback(state.getString("feedback", ""));
        }

        findViewById(R.id.btnBack).setOnClickListener(view -> finish());
        buildPaymentList();   // danh sách hình thức thanh toán chọn ngay trên màn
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
                if (quote != null) feedback("Giá đã thay đổi. Hãy xem lại tổng tiền và chọn lại hình thức thanh toán.");
                quote = current;
                payment = null;
                buildPaymentList();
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
        if (reviewed == null || card == null || card.expired()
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
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        qrDialog = new AlertDialog.Builder(this)
                .setTitle("Chuyển khoản QR (demo)")
                .setView(scroll)
                .setNegativeButton("Huỷ", null)
                .setPositiveButton("Tôi đã chuyển khoản", (dialog, which) -> {
                    // Giá hoặc ngày đổi trong lúc mở hộp thoại thì không thanh toán
                    if (reviewed.equals(quote) && payment == DemoCard.QR) pay(button, reviewed, DemoCard.QR);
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
                buildPaymentList();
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
        TextView book = findViewById(R.id.btnBook);
        String action = payment == DemoCard.QR ? "Hiện mã QR" : "Xác nhận đặt chỗ demo";
        book.setText(quote == null ? action : action + " · " + PricingUtil.money(quote.total));
        boolean ready = blocked == null && quote != null && payment != null && !payment.expired();
        book.setEnabled(ready);
        book.setAlpha(ready ? 1f : 0.5f);   // nút mờ khi chưa đủ điều kiện
        // Gợi ý lý do nút đang khoá (chỉ ghi đè khi ô thông báo trống hoặc đang là gợi ý cũ)
        String hint = "";
        if (quote != null && payment == null) hint = "Chọn hình thức thanh toán để tiếp tục.";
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
        showPrice();
    }

    // Chi tiết giá: tiền phòng bình thường, phí/thuế nhạt và nhỏ, dòng Tổng to, đậm, màu nhấn
    private void showPrice() {
        LinearLayout box = findViewById(R.id.llPrice);
        box.removeAllViews();
        if (quote == null) {
            box.addView(priceRow("Không có báo giá", "", 16, 0xFF17181C, false));
            return;
        }
        box.addView(priceRow(PricingUtil.money(quote.nightlyRate) + " × " + quote.nights + " đêm",
                PricingUtil.money(quote.roomTotal), 16, 0xFF17181C, false));
        box.addView(priceRow("Phí dịch vụ (" + Constants.FEE_PERCENT + "%)", PricingUtil.money(quote.fee), 14, 0xFF8A8D96, false));
        box.addView(priceRow("Thuế demo", PricingUtil.money(0), 14, 0xFF8A8D96, false));
        View line = new View(this);
        line.setBackgroundColor(0xFFDADCE0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 2);
        lp.topMargin = (int) (10 * getResources().getDisplayMetrics().density);
        box.addView(line, lp);
        box.addView(priceRow("Tổng", PricingUtil.money(quote.total), 22, 0xFF00838F, true));
    }

    // Một dòng giá: nhãn bên trái, số tiền bên phải
    private LinearLayout priceRow(String label, String value, int sp, int color, boolean bold) {
        float d = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, (int) (6 * d), 0, (int) (6 * d));
        TextView left = new TextView(this);
        left.setText(label);
        left.setTextSize(sp);
        left.setTextColor(color);
        TextView right = new TextView(this);
        right.setText(value);
        right.setTextSize(sp);
        right.setTextColor(color);
        if (bold) {
            left.setTypeface(null, android.graphics.Typeface.BOLD);
            right.setTypeface(null, android.graphics.Typeface.BOLD);
        }
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(right);
        return row;
    }

    // Danh sách hình thức thanh toán demo: chọn một dòng là xong (không cần màn riêng)
    private void buildPaymentList() {
        RadioGroup group = findViewById(R.id.rgPayment);
        group.setOnCheckedChangeListener(null);
        group.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        for (DemoCard card : DemoCard.values()) {
            RadioButton row = new RadioButton(this);
            row.setId(View.generateViewId());
            row.setMinHeight((int) (52 * d));
            String state = card.expired() ? " · Hết hạn" : card.declines ? " · Thẻ thử bị từ chối" : "";
            row.setText(card == DemoCard.QR ? card.label() + "\nQuét mã, không dùng thẻ"
                    : card.label() + "\nHạn dùng " + card.expiresText() + state);
            row.setEnabled(!card.expired());
            group.addView(row);
            if (payment == card) group.check(row.getId());
            row.setOnClickListener(v -> {
                payment = card;
                feedback("");
                showSummary();
            });
        }
    }

    private void feedback(String text) {
        ((TextView) findViewById(R.id.checkoutFeedback)).setText(text);
    }

    // Giữ chỗ ở server để người khác không đặt mất trong lúc đang thanh toán
    private void holdDates() {
        if (quote == null) return;
        String in = checkIn, out = checkOut;
        Net.run(this, () -> db.holdDates(listingId, in, out), seconds -> {
            blocked = null;   // server tự giữ chỗ và tự nhả sau thời hạn, màn hình không đếm giờ
            showSummary();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            // Mất mạng (0) thì vẫn cho bấm lại; server từ chối thì khoá nút ngay
            blocked = error.status == 0 ? null : error.getMessage();
            if (blocked == null) feedback(error.getMessage());
            showSummary();
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("checkIn", checkIn);
        state.putString("checkOut", checkOut);
        state.putInt("guests", guests);
        state.putInt("children", children);
        state.putSerializable(CheckoutQuote.EXTRA, quote);
        state.putString("payment", payment == null ? null : payment.id);
        state.putString("requestKey", requestKey);
        state.putSerializable("keyQuote", keyQuote);
        state.putString("feedback", ((TextView) findViewById(R.id.checkoutFeedback)).getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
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
