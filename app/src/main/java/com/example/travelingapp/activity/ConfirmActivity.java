package com.example.travelingapp.activity;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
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

import java.util.Locale;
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
    private AlertDialog paymentDialog;
    private AlertDialog qrDialog;     // hộp thoại mã QR đang mở
    private String blocked;           // lý do server không cho đặt (kín, trùng đơn của mình…)
    private boolean checkingQuote;
    private boolean submitting;
    private int reviewCount = -1;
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
        findViewById(R.id.editCheckoutDates).setOnClickListener(view -> editTrip());
        findViewById(R.id.editCheckoutGuests).setOnClickListener(view -> editTrip());
        findViewById(R.id.btnBook).setOnClickListener(this::confirm);
    }

    @Override protected void onResume() {
        super.onResume();
        if (db == null || isFinishing()) return;
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        if (!submitting) reloadQuote();
    }

    private void editTrip() {
        startActivityForResult(new Intent(this, SearchActivity.class)
                .putExtra(Constants.EXTRA_CHECK_IN, checkIn)
                .putExtra(Constants.EXTRA_CHECK_OUT, checkOut)
                .putExtra(Constants.EXTRA_GUESTS, guests)
                .putExtra(Constants.EXTRA_CHILDREN, children), Constants.REQ_SEARCH);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != Constants.REQ_SEARCH || resultCode != RESULT_OK || data == null) return;
        String newCheckIn = data.getStringExtra(Constants.EXTRA_CHECK_IN);
        String newCheckOut = data.getStringExtra(Constants.EXTRA_CHECK_OUT);
        int newGuests = data.getIntExtra(Constants.EXTRA_GUESTS, guests);
        int newChildren = data.getIntExtra(Constants.EXTRA_CHILDREN, children);
        if (Objects.equals(checkIn, newCheckIn) && Objects.equals(checkOut, newCheckOut)
                && guests == newGuests && children == newChildren) return;
        checkIn = newCheckIn;
        checkOut = newCheckOut;
        guests = newGuests;
        children = newChildren;
        quote = null;
        keyQuote = null;
        payment = null;
        blocked = null;
        requestKey = UUID.randomUUID().toString();
        feedback("");
    }

    // Tải lại chỗ ở từ server rồi tính lại báo giá (chạy nền, tránh chặn giao diện)
    private void reloadQuote() {
        checkingQuote = true;
        showSummary();
        Net.run(this, () -> db.getListing(listingId), found -> {
            boolean firstLoad = listing == null;
            listing = found;
            if (firstLoad && listing != null) Net.run(this, () -> db.getReviews(listingId).size(), count -> {
                reviewCount = count;
                showStayRating();
            }, error -> { });
            CheckoutQuote current = CheckoutQuote.from(listing, checkIn, checkOut, guests);
            if (current != null && (children > listing.maxChildren || guests - children > listing.maxAdults)) {
                current = null;
                feedback("Chỗ ở không đủ sức chứa cho số người lớn và trẻ em đã chọn.");
            }
            if (!Objects.equals(quote, current)) {
                if (quote != null) feedback("Giá đã thay đổi. Hãy xem lại tổng tiền và chọn lại hình thức thanh toán.");
                quote = current;
                payment = null;
            }
            // Chỉ đổi mã chống đặt trùng khi báo giá thật sự khác lần trước
            if (current != null && !current.equals(keyQuote)) {
                if (keyQuote != null) requestKey = UUID.randomUUID().toString();
                keyQuote = current;
            }
            if (listing == null || CancellationPolicy.forStay(listing) == null) feedback("Cần có chính sách đặt chỗ.");
            checkingQuote = quote != null;
            showSummary();
            holdDates();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            feedback("Không tải được thanh toán. Quay lại và thử lại.");
            quote = null;
            checkingQuote = false;
            showSummary();
        });
    }

    private void confirm(View button) {
        if (!button.isEnabled() || isFinishing() || paymentDialog != null) return;
        CheckoutQuote reviewed = quote;
        if (reviewed == null || new SessionManager(this).getUserId() != userId) return;

        DemoCard[] cards = DemoCard.values();
        String[] labels = new String[cards.length];
        int initialSelection = -1;
        for (int i = 0; i < cards.length; i++) {
            DemoCard card = cards[i];
            String state = card.expired() ? " · Hết hạn" : card.declines ? " · Thẻ thử bị từ chối" : "";
            labels[i] = card == DemoCard.QR ? card.label() + "\nQuét mã, không dùng thẻ"
                    : card.label() + "\nHạn dùng " + card.expiresText() + state;
            if (payment == card && !card.expired()) initialSelection = i;
        }

        paymentDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.payment_options)
                .setSingleChoiceItems(labels, initialSelection, (dialog, position) ->
                        updatePaymentAction((AlertDialog) dialog, cards[position]))
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton("Tiếp tục", (dialog, which) -> {
                    int selected = ((AlertDialog) dialog).getListView().getCheckedItemPosition();
                    if (selected < 0 || !reviewed.equals(quote) || !button.isEnabled()
                            || new SessionManager(this).getUserId() != userId) return;
                    DemoCard card = cards[selected];
                    if (card.expired()) return;
                    payment = card;
                    feedback("");
                    if (card == DemoCard.QR) showQr(button, reviewed);
                    else pay(button, reviewed, card);
                }).show();
        updatePaymentAction(paymentDialog, initialSelection < 0 ? null : cards[initialSelection]);
        paymentDialog.setOnDismissListener(dialog -> paymentDialog = null);
    }

    private void updatePaymentAction(AlertDialog dialog, DemoCard card) {
        TextView action = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        action.setText(card == DemoCard.QR ? "Hiện mã QR" : "Xác nhận đặt chỗ demo");
        action.setEnabled(card != null && !card.expired());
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
        submitting = true;
        button.setEnabled(false);
        findViewById(R.id.editCheckoutDates).setEnabled(false);
        findViewById(R.id.editCheckoutGuests).setEnabled(false);
        feedback("Đang xác nhận thanh toán demo…");
        // Server kiểm tra lại giá, chính sách, lịch trống, thẻ rồi mới tạo đơn
        Net.run(this, () -> db.confirmBooking(reviewed, card, true, requestKey, children), bookingId -> {
            BookingAlerts.show(this, userId, bookingId, "confirmed", "Đã xác nhận đặt chỗ");
            startActivity(new Intent(this, SuccessActivity.class)
                    .putExtra(BookingDetailsActivity.BOOKING_ID, bookingId));
            finish();
        }, error -> {
            submitting = false;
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
        TextView book = findViewById(R.id.btnBook);
        boolean editable = !checkingQuote && !submitting;
        boolean ready = editable && blocked == null && quote != null;
        findViewById(R.id.editCheckoutDates).setEnabled(editable);
        findViewById(R.id.editCheckoutGuests).setEnabled(editable);
        book.setEnabled(ready);
        book.setAlpha(ready ? 1f : 0.5f);
        if (listing != null) {
            String amount = PricingUtil.money(listing.price);
            SpannableString rate = new SpannableString(getString(R.string.checkout_rate, amount));
            rate.setSpan(new StyleSpan(Typeface.BOLD), 0, amount.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            rate.setSpan(new RelativeSizeSpan(1.25f), 0, amount.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ((TextView) findViewById(R.id.tvCheckoutRate)).setText(rate);
            ((TextView) findViewById(R.id.tvName)).setText(listing.name);
            showStayRating();
            if (listing.image != null) com.example.travelingapp.util.Images.show(findViewById(R.id.imgThumb), listing.image);
        }
        ((TextView) findViewById(R.id.tvCheckoutDates)).setText(DateUtil.stayDates(checkIn, checkOut));
        ((TextView) findViewById(R.id.tvCheckoutGuests)).setText(getString(R.string.checkout_guest_count, guests));
        showPaymentOption(R.id.checkoutPayInFull, R.string.pay_in_full, quote == null ? "" :
                getString(R.string.checkout_pay_full_summary, PricingUtil.money(quote.total)));
        showPaymentOption(R.id.checkoutPayPartial, R.string.pay_a_part_now_coming_soon,
                getString(R.string.checkout_pay_partial_summary));
        showPrice();
    }

    private void showStayRating() {
        TextView label = findViewById(R.id.tvCheckoutRating);
        label.setVisibility(listing.rating > 0 ? View.VISIBLE : View.GONE);
        if (listing.rating <= 0) return;
        String score = String.format(Locale.forLanguageTag("vi"), "★ %.1f", listing.rating);
        if (reviewCount > 0) score += " (" + reviewCount + ")";
        SpannableString rating = new SpannableString(score);
        rating.setSpan(new ForegroundColorSpan(0xFFB97800), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setText(rating);
    }

    private void showPaymentOption(int id, int titleId, String description) {
        String title = getString(titleId);
        SpannableString text = new SpannableString(description.isEmpty() ? title : title + "\n" + description);
        text.setSpan(new StyleSpan(Typeface.BOLD), 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (!description.isEmpty()) {
            text.setSpan(new ForegroundColorSpan(getColor(R.color.tv_hint)), title.length() + 1,
                    text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        ((TextView) findViewById(id)).setText(text);
    }

    private void showPrice() {
        LinearLayout box = findViewById(R.id.llPrice);
        box.removeAllViews();
        if (quote == null) {
            box.addView(priceRow(checkingQuote ? "Đang tải báo giá…" : "Không có báo giá cho ngày và số khách này.", ""));
            return;
        }
        box.addView(priceRow(PricingUtil.money(quote.nightlyRate) + " × " + quote.nights + " đêm",
                PricingUtil.money(quote.roomTotal)));
        box.addView(priceRow("Phí dịch vụ (" + Constants.FEE_PERCENT + "%)", PricingUtil.money(quote.fee)));
        box.addView(priceRow("Thuế demo", PricingUtil.money(0)));
        View line = new View(this);
        line.setBackgroundColor(getColor(R.color.tv_border));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(5);
        box.addView(line, lp);
        box.addView(priceRow(getString(R.string.checkout_total_currency, PricingUtil.currency()),
                PricingUtil.money(quote.total)));
    }

    // Một dòng giá: nhãn bên trái, số tiền bên phải
    private LinearLayout priceRow(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, dp(6));
        int color = getColor(R.color.tv_text);
        TextView left = new TextView(this);
        left.setText(label);
        left.setTextSize(14);
        left.setTextColor(color);
        left.setPadding(0, 0, dp(8), 0);
        TextView right = new TextView(this);
        right.setText(value);
        right.setTextSize(14);
        right.setTextColor(color);
        right.setTypeface(null, Typeface.BOLD);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(right);
        return row;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void feedback(String text) {
        TextView label = findViewById(R.id.checkoutFeedback);
        label.setText(text);
        label.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // Giữ chỗ ở server để người khác không đặt mất trong lúc đang thanh toán
    private void holdDates() {
        if (quote == null) return;
        String in = checkIn, out = checkOut;
        Net.run(this, () -> db.holdDates(listingId, in, out), seconds -> {
            if (blocked != null) feedback("");
            blocked = null;   // server tự giữ chỗ và tự nhả sau thời hạn, màn hình không đếm giờ
            checkingQuote = false;
            showSummary();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            // Mất mạng (0) thì vẫn cho bấm lại; server từ chối thì khoá nút ngay
            blocked = error.status == 0 ? null : error.getMessage();
            feedback(error.getMessage());
            checkingQuote = false;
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
        if (paymentDialog != null) paymentDialog.dismiss();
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
