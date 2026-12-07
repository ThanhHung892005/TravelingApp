package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.CancellationPolicy;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.DemoReceipt;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public class BookingDetailsActivity extends AppCompatActivity {
    public static final String BOOKING_ID = "booking_id";
    public static final String ALERT_EVENT = "alert_event";
    private SpecScreen screen;
    private int savedScroll;

    private final ActivityResultLauncher<String> receiptFile = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/plain"), uri -> {
                if (uri == null) return;
                try {
                    Booking booking = loadBooking(false);
                    if (!DemoReceipt.available(booking)) {
                        Toast.makeText(this, "Receipt unavailable.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                        if (output == null) throw new IOException("Document unavailable");
                        output.write(DemoReceipt.text(booking).getBytes(StandardCharsets.UTF_8));
                    }
                    Toast.makeText(this, "Demo receipt saved.", Toast.LENGTH_SHORT).show();
                } catch (IOException | RuntimeException error) {
                    Toast.makeText(this, "Could not save the demo receipt.", Toast.LENGTH_SHORT).show();
                }
            });

    public static Intent open(Context context, int id) {
        return new Intent(context, BookingDetailsActivity.class).putExtra(BOOKING_ID, id);
    }

    public static String status(Booking booking) {
        if (Constants.STATUS_CANCELLED.equals(booking.status)) return "Cancelled";
        if (Constants.STATUS_COMPLETED.equals(booking.status)) return "Completed";
        if (Constants.STATUS_PAID.equals(booking.status)) {
            return DateUtil.daysUntil(booking.checkIn) < 0 ? "In progress" : "Confirmed";
        }
        if (Constants.STATUS_PAYMENT_FAILED.equals(booking.status)) return "Payment failed";
        return "Payment pending";
    }

    public static String dates(Booking booking) {
        int nights = DateUtil.nights(booking.checkIn, booking.checkOut);
        return DateUtil.stayDates(booking.checkIn, booking.checkOut) + "\n" + nights
                + (nights == 1 ? " night" : " nights") + " · " + booking.guests
                + (booking.guests == 1 ? " guest" : " guests");
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) savedScroll = state.getInt("scroll");
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("scroll", screen == null ? savedScroll : screen.scroll.getScrollY());
        super.onSaveInstanceState(state);
    }

    private Booking loadBooking(boolean markAlertRead) {
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            int user = new SessionManager(this).getUserId();
            Booking booking = db.getOwnedBooking(user, getIntent().getIntExtra(BOOKING_ID, -1));
            if (markAlertRead && booking != null) {
                db.markBookingAlertRead(user, booking.id, getIntent().getStringExtra(ALERT_EVENT));
            }
            return booking;
        }
    }

    private void refresh() {
        int scrollY = screen == null ? savedScroll : screen.scroll.getScrollY();
        screen = new SpecScreen(this, "Booking details", this::finish);
        setContentView(screen.root);
        Booking booking;
        try {
            booking = loadBooking(true);
        } catch (SQLiteException error) {
            screen.heading("Booking details unavailable");
            screen.body.addView(screen.button("Retry", this::refresh, false));
            return;
        }
        if (booking == null) {
            screen.heading("Booking unavailable");
            return;
        }
        screen.heading(booking.listingName);
        screen.paragraph(status(booking) + " · #" + Booking.displayId(booking.id));
        screen.card("Your stay", dates(booking));
        boolean hasReceipt = DemoReceipt.available(booking);
        String amount = PricingUtil.money(booking.total) + " USD";
        screen.card("Payment", hasReceipt
                ? "Total paid (demo) · " + amount + "\n" + DemoReceipt.payment(booking)
                        + "\nPayment reference · " + booking.refCode + "\nBooked " + booking.createdAt
                : "Quoted total · " + amount + "\n" + status(booking));
        if (Constants.STATUS_CANCELLED.equals(booking.status)) {
            screen.card("Cancellation", "Simulated refund · " + PricingUtil.money(booking.refund)
                    + "\nRefund status · Demo only");
        }
        if (hasReceipt) screen.body.addView(screen.button("View demo receipt", () ->
                new AlertDialog.Builder(this)
                        .setTitle("Demo receipt")
                        .setMessage(DemoReceipt.text(booking))
                        .setNegativeButton("Close", null)
                        .setPositiveButton("Save copy", (dialog, which) ->
                                receiptFile.launch(Booking.displayId(booking.id) + "-demo-receipt.txt"))
                        .show(), false));
        screen.body.addView(screen.button("View cancellation policy", () ->
                startActivity(StayInformationActivity.openBookedPolicy(this, booking.id)), false));
        screen.body.addView(screen.button("Contact support", () -> startActivity(ChatActivity.open(this, booking.id)), false));
        if (Constants.STATUS_COMPLETED.equals(booking.status)) {
            screen.body.addView(screen.button("View stay and write a review", () -> startActivity(
                    new Intent(this, DetailActivity.class)
                            .putExtra(Constants.EXTRA_LISTING_ID, booking.listingId)
                            .putExtra(Constants.EXTRA_CHECK_IN, DateUtil.addDays(1))
                            .putExtra(Constants.EXTRA_CHECK_OUT, DateUtil.addDays(2))
                            .putExtra(Constants.EXTRA_GUESTS, booking.guests)), false));
        }
        if (CancellationPolicy.canCancel(booking)) {
            screen.action("Cancel booking", () -> startActivity(new Intent(this, CancelBookingActivity.class)
                    .putExtra(BOOKING_ID, booking.id)), false);
        }
        SpecScreen active = screen;
        active.scroll.post(() -> active.scroll.scrollTo(0, scrollY));
    }
}
