package com.example.travelingapp.activity;

import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.InputFilter;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.db.DatabaseHelper;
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
        SpecScreen screen = new SpecScreen(this, "Cancel booking", this::finish);
        setContentView(screen.root);
        reason = null;
        Booking booking;
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            booking = db.getOwnedBooking(userId, bookingId);
        } catch (SQLiteException error) {
            screen.heading("Could not load the refund estimate");
            screen.action("Retry", () -> render(message, draft), true);
            return;
        }
        CancellationPolicy.Quote quote = booking == null ? null
                : CancellationPolicy.quote(booking, SystemClock.elapsedRealtime());
        if (quote == null) {
            screen.heading("Cancellation unavailable");
            screen.action("Back to booking", this::finish, true);
            return;
        }
        screen.heading("Cancel your booking?");
        screen.paragraph("Review your refund estimate before you confirm.");
        screen.card(booking.listingName, "#" + Booking.displayId(bookingId) + "\n" + BookingDetailsActivity.dates(booking));
        screen.card("Refund estimate", "Amount paid · " + PricingUtil.money(quote.amountPaid)
                + "\nCancellation fee · " + PricingUtil.money(quote.amountPaid - quote.refund)
                + "\nEstimated refund · " + PricingUtil.money(quote.refund));
        reason = new EditText(this);
        reason.setHint("Reason (optional)");
        reason.setFilters(new InputFilter[]{new InputFilter.LengthFilter(250)});
        reason.setText(draft);
        reason.setMinHeight(screen.dp(48));
        screen.body.addView(reason, -1, -2);
        screen.paragraph(message.isEmpty() ? "Demo estimate valid for 5 minutes." : message);
        screen.action("Keep booking", this::finish, false);
        confirm = screen.action("Confirm cancellation", () -> submit(quote), true);
    }

    private void submit(CancellationPolicy.Quote quote) {
        if (!confirm.isEnabled()) return;
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        confirm.setEnabled(false);
        String draft = reason.getText().toString();
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            double refund = db.cancelBooking(userId, quote, draft.trim());
            if (refund < 0) {
                render("The estimate expired or changed. Review it and confirm again.", draft);
                return;
            }
        } catch (SQLiteException error) {
            render("Cancellation could not be saved. Try again.", draft);
            return;
        }
        BookingAlerts.show(this, userId, bookingId, "cancelled", "Booking cancelled");
        finish();
    }
}
