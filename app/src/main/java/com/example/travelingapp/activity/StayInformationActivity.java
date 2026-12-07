package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.CancellationPolicy;
import com.example.travelingapp.util.CheckoutQuote;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

public class StayInformationActivity extends AppCompatActivity {
    public static Intent open(Context context, int stay, String checkIn, boolean location) {
        return new Intent(context, StayInformationActivity.class)
                .putExtra(Constants.EXTRA_LISTING_ID, stay)
                .putExtra(Constants.EXTRA_CHECK_IN, checkIn)
                .putExtra("location", location);
    }

    public static Intent openCheckoutPolicy(Context context, CheckoutQuote quote) {
        return open(context, quote.stayId, quote.checkIn, false).putExtra(CheckoutQuote.EXTRA, quote);
    }

    public static Intent openBookedPolicy(Context context, int bookingId) {
        return new Intent(context, StayInformationActivity.class).putExtra(BookingDetailsActivity.BOOKING_ID, bookingId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        render();
    }

    private void render() {
        boolean location = getIntent().getBooleanExtra("location", false);
        SpecScreen screen = new SpecScreen(this, location ? "Location" : "Policies", this::finish);
        setContentView(screen.root);
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            if (getIntent().hasExtra(BookingDetailsActivity.BOOKING_ID)) {
                int user = new SessionManager(this).getUserId();
                Booking booking = db.getOwnedBooking(user, getIntent().getIntExtra(BookingDetailsActivity.BOOKING_ID, -1));
                showBookedPolicy(screen, booking);
                return;
            }
            Listing stay = db.getListing(getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1));
            if (stay == null) {
                screen.heading("Stay unavailable");
            } else if (location) {
                screen.heading(stay.name);
                screen.card("Area", stay.location);
                screen.paragraph("Exact location is unavailable for this stay.");
            } else {
                showStayPolicy(screen, stay);
            }
        } catch (SQLiteException error) {
            screen.heading("Could not load stay information");
            screen.action("Retry", this::render, true);
        }
    }

    private void showStayPolicy(SpecScreen screen, Listing stay) {
        screen.heading("Know before you book");
        screen.paragraph(stay.name);
        CancellationPolicy.Terms terms = CancellationPolicy.forStay(stay);
        if (terms == null) {
            screen.card("Policy unavailable", "This stay needs a cancellation policy before it can be booked.");
            screen.action("Back", this::finish, false);
            return;
        }
        CheckoutQuote quote = (CheckoutQuote) getIntent().getSerializableExtra(CheckoutQuote.EXTRA);
        if (quote != null && !quote.equals(CheckoutQuote.from(stay, quote.checkIn, quote.checkOut, quote.guests))) {
            screen.card("Checkout changed", "Return to checkout to review the updated policy and total.");
            screen.action("Back to checkout", this::finish, true);
            return;
        }
        screen.card("House rules", terms.hours() + "\nMaximum occupancy · " + stay.guestsMax + " guests");
        String checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        showTimeline(screen, terms, checkIn, 0);
        screen.action("Done", () -> {
            if (quote != null) setResult(RESULT_OK, new Intent().putExtra(CheckoutQuote.EXTRA, quote));
            finish();
        }, true);
    }

    private void showBookedPolicy(SpecScreen screen, Booking booking) {
        CancellationPolicy.Terms terms = booking == null ? null : CancellationPolicy.forBooking(booking);
        if (terms == null) {
            screen.heading("Booking policy unavailable");
            return;
        }
        screen.heading("Booking policy");
        screen.paragraph(booking.listingName);
        screen.card("Your stay", BookingDetailsActivity.dates(booking) + "\n" + terms.hours());
        showTimeline(screen, terms, booking.checkIn, booking.id);
        screen.action("Done", this::finish, true);
    }

    private void showTimeline(SpecScreen screen, CancellationPolicy.Terms terms, String checkIn, int bookingId) {
        screen.card("Cancellation", terms.timeline(checkIn));
        screen.paragraph(terms.deviceZone ? "Demo terms · device time zone (" + terms.zone.getId() + ")"
                : "Demo terms · stay time zone (" + terms.zone.getId() + ")");
        screen.body.addView(screen.button("Contact support", () -> startActivity(ChatActivity.open(this, bookingId)), false));
    }
}
