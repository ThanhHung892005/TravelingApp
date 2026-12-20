package com.example.travelingapp.activity;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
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
        SpecScreen screen = new SpecScreen(this, location ? "Vị trí" : "Chính sách", this::finish);
        setContentView(screen.root);
        screen.paragraph("Đang tải…");
        boolean booked = getIntent().hasExtra(BookingDetailsActivity.BOOKING_ID);
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                if (booked) {
                    int user = new SessionManager(this).getUserId();
                    return db.getOwnedBooking(user, getIntent().getIntExtra(BookingDetailsActivity.BOOKING_ID, -1));
                }
                return db.getListing(getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1));
            }
        }, result -> {
            SpecScreen ready = new SpecScreen(this, location ? "Vị trí" : "Chính sách", this::finish);
            setContentView(ready.root);
            showResult(ready, result, booked, location);
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            SpecScreen failed = new SpecScreen(this, location ? "Vị trí" : "Chính sách", this::finish);
            setContentView(failed.root);
            failed.heading("Không tải được thông tin chỗ ở");
            failed.action("Thử lại", this::render, true);
        });
    }

    private void showResult(SpecScreen screen, Object result, boolean booked, boolean location) {
        {
            if (booked) {
                showBookedPolicy(screen, (Booking) result);
                return;
            }
            Listing stay = (Listing) result;
            if (stay == null) {
                screen.heading("Không có chỗ ở");
            } else if (location) {
                screen.heading(stay.name);
                if (!stay.address.isEmpty()) screen.card("Địa chỉ", stay.address);
                screen.card("Khu vực", stay.locality);
                if (stay.coordinates.isEmpty()) {
                    screen.paragraph(stay.address.isEmpty()
                            ? "Chủ nhà chưa nhập địa chỉ, bản đồ chỉ tìm theo khu vực."
                            : "Chủ nhà chưa ghim toạ độ, bản đồ sẽ tìm theo địa chỉ.");
                }
                screen.action("Mở Google Maps", () -> openMap(stay), true);
            } else {
                showStayPolicy(screen, stay);
            }
        }
    }

    // Mở ứng dụng bản đồ bằng Intent: có toạ độ thì ghim đúng điểm, không thì tìm theo địa chỉ
    private void openMap(Listing stay) {
        String query = !stay.coordinates.isEmpty()
                ? stay.coordinates + "(" + Uri.encode(stay.name) + ")"
                : Uri.encode(stay.address.isEmpty() ? stay.location : stay.address + ", " + stay.location);
        String center = stay.coordinates.isEmpty() ? "0,0" : stay.coordinates;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + center + "?q=" + query)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Máy chưa có ứng dụng bản đồ", Toast.LENGTH_LONG).show();
        }
    }

    private void showStayPolicy(SpecScreen screen, Listing stay) {
        screen.heading("Cần biết trước khi đặt");
        screen.paragraph(stay.name);
        CancellationPolicy.Terms terms = CancellationPolicy.forStay(stay);
        if (terms == null) {
            screen.card("Chưa có chính sách", "Chỗ ở này cần có chính sách huỷ trước khi đặt.");
            screen.action("Quay lại", this::finish, false);
            return;
        }
        CheckoutQuote quote = (CheckoutQuote) getIntent().getSerializableExtra(CheckoutQuote.EXTRA);
        if (quote != null && !quote.equals(CheckoutQuote.from(stay, quote.checkIn, quote.checkOut, quote.guests))) {
            screen.card("Thanh toán đã thay đổi", "Quay lại thanh toán để xem chính sách và tổng tiền mới.");
            screen.action("Về trang thanh toán", this::finish, true);
            return;
        }
        screen.card("Nội quy", terms.hours() + "\nSố khách tối đa · " + stay.guestsMax + " khách\n"
                + getString(R.string.trip_children_policy));
        String checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        screen.card("Huỷ đơn", terms.summary(checkIn, java.time.Instant.now()));
        screen.body.addView(screen.button("Hỏi trợ lý du lịch", () ->
                startActivity(new Intent(this, AgentChatHistoryActivity.class)), false));
        screen.action("Xong", () -> {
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
        screen.action("Xong", this::finish, true);
    }

    private void showTimeline(SpecScreen screen, CancellationPolicy.Terms terms, String checkIn, int bookingId) {
        screen.card("Huỷ đơn", terms.timeline(checkIn));
        screen.paragraph(terms.deviceZone ? "Múi giờ thiết bị (" + terms.zone.getId() + ")"
                : "Múi giờ chỗ ở (" + terms.zone.getId() + ")");
        screen.body.addView(screen.button("Hỏi trợ lý du lịch", () ->
                startActivity(new Intent(this, AgentChatHistoryActivity.class)), false));
    }
}
