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
                screen.heading("Không có chỗ ở");
            } else if (location) {
                screen.heading(stay.name);
                screen.card("Area", stay.location);
                screen.paragraph("Chưa có vị trí chính xác của chỗ ở này.");
            } else {
                showStayPolicy(screen, stay);
            }
        } catch (SQLiteException error) {
            screen.heading("Không tải được thông tin chỗ ở");
            screen.action("Retry", this::render, true);
        }
    }

    private void showStayPolicy(SpecScreen screen, Listing stay) {
        screen.heading("Cần biết trước khi đặt");
        screen.paragraph(stay.name);
        CancellationPolicy.Terms terms = CancellationPolicy.forStay(stay);
        if (terms == null) {
            screen.card("Chưa có chính sách", "Chỗ ở này cần có chính sách huỷ trước khi đặt.");
            screen.action("Back", this::finish, false);
            return;
        }
        CheckoutQuote quote = (CheckoutQuote) getIntent().getSerializableExtra(CheckoutQuote.EXTRA);
        if (quote != null && !quote.equals(CheckoutQuote.from(stay, quote.checkIn, quote.checkOut, quote.guests))) {
            screen.card("Thanh toán đã thay đổi", "Quay lại thanh toán để xem chính sách và tổng tiền mới.");
            screen.action("Về trang thanh toán", this::finish, true);
            return;
        }
        screen.card("Nội quy", terms.hours() + "\nSố khách tối đa · " + stay.guestsMax + " guests");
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
            screen.heading("Chưa có chính sách đặt chỗ");
            return;
        }
        screen.heading("Chính sách đặt chỗ");
        screen.paragraph(booking.listingName);
        screen.card("Kỳ nghỉ của bạn", BookingDetailsActivity.dates(booking) + "\n" + terms.hours());
        showTimeline(screen, terms, booking.checkIn, booking.id);
        screen.action("Done", this::finish, true);
    }

    private void showTimeline(SpecScreen screen, CancellationPolicy.Terms terms, String checkIn, int bookingId) {
        screen.card("Cancellation", terms.timeline(checkIn));
        screen.paragraph(terms.deviceZone ? "Điều khoản demo · múi giờ thiết bị (" + terms.zone.getId() + ")"
                : "Điều khoản demo · múi giờ chỗ ở (" + terms.zone.getId() + ")");
        screen.body.addView(screen.button("Liên hệ hỗ trợ", () -> startActivity(ChatActivity.open(this, bookingId)), false));
    }
}
