package com.example.travelingapp.activity;

import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.BookingAlerts;
import com.example.travelingapp.util.CancellationPolicy;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

public class CancelBookingActivity extends AppCompatActivity {
    private EditText reason;
    private MaterialButton confirm;
    private int userId;
    private int bookingId;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        bookingId = getIntent().getIntExtra(BookingDetailsActivity.BOOKING_ID, -1);
        render("", state == null ? "" : state.getString("draft", ""));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (reason != null) state.putString("draft", reason.getText().toString());
        super.onSaveInstanceState(state);
    }

    private void render(String message, String draft) {
        SpecScreen screen = new SpecScreen(this, "Huỷ đặt chỗ", this::finish);
        setContentView(screen.root);
        reason = null;
        screen.paragraph("Đang tải…");
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getOwnedBooking(userId, bookingId);
            }
        }, booking -> showQuote(booking, message, draft), error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            SpecScreen failed = new SpecScreen(this, "Huỷ đặt chỗ", this::finish);
            setContentView(failed.root);
            failed.heading("Không tải được ước tính hoàn tiền");
            failed.action("Thử lại", () -> render(message, draft), true);
        });
    }

    private void showQuote(Booking booking, String message, String draft) {
        SpecScreen screen = new SpecScreen(this, "Huỷ đặt chỗ", this::finish);
        setContentView(screen.root);
        CancellationPolicy.Quote quote = booking == null ? null
                : CancellationPolicy.quote(booking, SystemClock.elapsedRealtime());
        if (quote == null) {
            screen.heading("Không thể huỷ");
            screen.action("Về đơn đặt chỗ", this::finish, true);
            return;
        }
        screen.heading("Huỷ đặt chỗ này?");
        screen.paragraph("Xem ước tính hoàn tiền trước khi xác nhận.");
        screen.card(booking.listingName, "#" + Booking.displayId(bookingId) + "\n" + BookingDetailsActivity.dates(booking));
        screen.card("Ước tính hoàn tiền", "Tổng tiền đặt chỗ · " + PricingUtil.money(quote.amountPaid)
                + "\nPhí huỷ · " + PricingUtil.money(quote.amountPaid - quote.refund)
                + "\nHoàn tiền ước tính · " + PricingUtil.money(quote.refund));
        reason = new EditText(this);
        reason.setHint("Lý do (tuỳ chọn)");
        reason.setFilters(new InputFilter[]{new InputFilter.LengthFilter(250)});
        reason.setText(draft);
        reason.setMinHeight(screen.dp(48));
        screen.body.addView(reason, -1, -2);
        screen.paragraph(message.isEmpty() ? "Ước tính có hiệu lực trong 5 phút." : message);
        screen.action("Giữ đặt chỗ", this::finish, false);
        confirm = screen.action("Xác nhận huỷ", () -> submit(quote), true);
    }

    private void submit(CancellationPolicy.Quote quote) {
        if (!confirm.isEnabled()) return;
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        confirm.setEnabled(false);
        String draft = reason.getText().toString();
        // Server tính lại số tiền hoàn; lệch với ước tính đã hiện thì trả 409
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.cancelBooking(bookingId, quote.refund, draft.trim());
            }
        }, refund -> {
            BookingAlerts.show(this, userId, bookingId, "cancelled", "Đã huỷ đặt chỗ");
            finish();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
            } else if (error.status == 409) {
                render("Ước tính đã hết hạn hoặc thay đổi. Hãy xem lại và xác nhận lần nữa.", draft);
            } else {
                render("Không lưu được việc huỷ. Hãy thử lại.", draft);
            }
        });
    }
}
