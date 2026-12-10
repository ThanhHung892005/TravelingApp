package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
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
    private Booking lastBooking;

    private final ActivityResultLauncher<String> receiptFile = registerForActivityResult(
            new ActivityResultContracts.CreateDocument("text/plain"), uri -> {
                if (uri == null) return;
                try {
                    Booking booking = lastBooking;   // đơn đã tải ở lần refresh gần nhất
                    if (!DemoReceipt.available(booking)) {
                        Toast.makeText(this, "Không có biên lai.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    try (OutputStream output = getContentResolver().openOutputStream(uri)) {
                        if (output == null) throw new IOException("Không có tài liệu");
                        output.write(DemoReceipt.text(booking).getBytes(StandardCharsets.UTF_8));
                    }
                    Toast.makeText(this, "Đã lưu biên lai demo.", Toast.LENGTH_SHORT).show();
                } catch (IOException | RuntimeException error) {
                    Toast.makeText(this, "Không lưu được biên lai demo.", Toast.LENGTH_SHORT).show();
                }
            });

    public static Intent open(Context context, int id) {
        return new Intent(context, BookingDetailsActivity.class).putExtra(BOOKING_ID, id);
    }

    public static String status(Booking booking) {
        if (Constants.STATUS_CANCELLED.equals(booking.status)) return "Đã huỷ";
        if (Constants.STATUS_COMPLETED.equals(booking.status)) return "Đã hoàn tất";
        if (Constants.STATUS_PAID.equals(booking.status)) {
            return DateUtil.daysUntil(booking.checkIn) < 0 ? "Đang xử lý" : "Đã xác nhận";
        }
        if (Constants.STATUS_PAYMENT_FAILED.equals(booking.status)) return "Thanh toán thất bại";
        return "Chờ thanh toán";
    }

    public static String dates(Booking booking) {
        int nights = DateUtil.nights(booking.checkIn, booking.checkOut);
        return DateUtil.stayDates(booking.checkIn, booking.checkOut) + "\n" + nights
                + " đêm" + " · " + booking.guests
                + " khách";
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
        try (ApiClient db = new ApiClient(this)) {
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
        screen = new SpecScreen(this, "Chi tiết đặt chỗ", this::finish);
        setContentView(screen.root);
        screen.paragraph("Đang tải…");
        SpecScreen loading = screen;
        Net.run(this, () -> loadBooking(true), booking -> {
            if (screen == loading) show(booking, scrollY);
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            screen = new SpecScreen(this, "Chi tiết đặt chỗ", this::finish);
            setContentView(screen.root);
            screen.heading("Không có chi tiết đặt chỗ");
            screen.body.addView(screen.button("Thử lại", this::refresh, false));
        });
    }

    private void show(Booking booking, int scrollY) {
        lastBooking = booking;
        screen = new SpecScreen(this, "Chi tiết đặt chỗ", this::finish);
        setContentView(screen.root);
        if (booking == null) {
            screen.heading("Không có đơn đặt chỗ");
            return;
        }
        screen.heading(booking.listingName);
        screen.paragraph(status(booking) + " · #" + Booking.displayId(booking.id));
        screen.card("Kỳ nghỉ của bạn", dates(booking));
        boolean hasReceipt = DemoReceipt.available(booking);
        String amount = PricingUtil.money(booking.total);
        screen.card("Thanh toán", hasReceipt
                ? "Tổng đã trả (demo) · " + amount + "\n" + DemoReceipt.payment(booking)
                        + "\nMã thanh toán · " + booking.refCode + "\nĐặt lúc " + booking.createdAt
                : "Tổng báo giá · " + amount + "\n" + status(booking));
        if (Constants.STATUS_CANCELLED.equals(booking.status)) {
            screen.card("Chính sách huỷ", "Hoàn tiền mô phỏng · " + PricingUtil.money(booking.refund)
                    + "\nTrạng thái hoàn tiền · Chỉ demo");
        }
        if (hasReceipt) screen.body.addView(screen.button("Xem biên lai demo", () ->
                new AlertDialog.Builder(this)
                        .setTitle("Biên lai demo")
                        .setMessage(DemoReceipt.text(booking))
                        .setNegativeButton("Đóng", null)
                        .setPositiveButton("Lưu bản sao", (dialog, which) ->
                                receiptFile.launch(Booking.displayId(booking.id) + "-demo-receipt.txt"))
                        .show(), false));
        screen.body.addView(screen.button("Xem chính sách huỷ", () ->
                startActivity(StayInformationActivity.openBookedPolicy(this, booking.id)), false));
        screen.body.addView(screen.button("Nhắn chủ nhà",
                () -> startActivity(ChatActivity.openHost(this, booking.listingId, 0)), false));
        screen.body.addView(screen.button("Hỏi trợ lý AI về đơn này",
                () -> startActivity(ChatActivity.open(this, booking.id)), false));
        if (Constants.STATUS_COMPLETED.equals(booking.status)) {
            screen.body.addView(screen.button("Xem chỗ ở và viết đánh giá", () -> startActivity(
                    new Intent(this, DetailActivity.class)
                            .putExtra(Constants.EXTRA_LISTING_ID, booking.listingId)
                            .putExtra(Constants.EXTRA_CHECK_IN, DateUtil.addDays(1))
                            .putExtra(Constants.EXTRA_CHECK_OUT, DateUtil.addDays(2))
                            .putExtra(Constants.EXTRA_GUESTS, booking.guests)), false));
        }
        if (CancellationPolicy.canCancel(booking)) {
            screen.action("Huỷ đặt chỗ", () -> startActivity(new Intent(this, CancelBookingActivity.class)
                    .putExtra(BOOKING_ID, booking.id)), false);
        }
        SpecScreen active = screen;
        active.scroll.post(() -> active.scroll.scrollTo(0, scrollY));
    }
}
