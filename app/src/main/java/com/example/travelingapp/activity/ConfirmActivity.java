package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.Random;

// Màn "Xác nhận và thanh toán": tính tiền, đếm ngược giữ chỗ, thanh toán MÔ PHỎNG, ghi đơn vào SQLite.
public class ConfirmActivity extends AppCompatActivity {

    private DatabaseHelper db;
    private Listing listing;
    private String checkIn, checkOut;
    private int guests, nights, userId;
    private double total;
    private CountDownTimer holdTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_confirm);

        db = new DatabaseHelper(this);
        userId = new SessionManager(this).getUserId();

        int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);

        listing = db.getListing(listingId);
        nights = DateUtil.nights(checkIn, checkOut);
        total = PricingUtil.total(listing.price, nights);   // đủ số đêm, không còn lỗi "x 1 night"

        showSummary();
        startHoldTimer();

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        // Sửa ngày/khách: mở lại SearchActivity (điền sẵn giá trị hiện tại) rồi nhận kết quả
        findViewById(R.id.btnEdit).setOnClickListener(v -> {
            Intent i = new Intent(this, SearchActivity.class);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            startActivityForResult(i, Constants.REQ_SEARCH);
        });
        // "Trả một phần trước" là chức năng giai đoạn 2: RadioButton đang bị vô hiệu hoá

        findViewById(R.id.btnBook).setOnClickListener(v -> {
            // Kiểm tra lại lần cuối vì có thể người khác vừa đặt
            if (!db.isAvailable(listing.id, checkIn, checkOut)) {
                Toast.makeText(this, getString(R.string.err_date_just_booked), Toast.LENGTH_SHORT).show();
                return;
            }
            if (db.hasOverlappingBooking(userId, checkIn, checkOut)) {
                Toast.makeText(this, getString(R.string.err_overlap_other_booking), Toast.LENGTH_SHORT).show();
                return;
            }
            // Chủ nhà có thể vừa đổi giá trong lúc khách đang xem: báo và tính lại, không thu giá cũ
            Listing fresh = db.getListing(listing.id);
            if (fresh != null && fresh.price != listing.price) {
                listing = fresh;
                total = PricingUtil.total(listing.price, nights);
                showSummary();
                Toast.makeText(this, getString(R.string.err_price_changed), Toast.LENGTH_LONG).show();
                return;
            }
            String ref = makeRefCode();
            // DB kiểm tra lại mọi quy tắc; trả -1 thì không báo thành công giả
            long bookingId = db.insertBooking(userId, listing.id, checkIn, checkOut, guests,
                    total, Constants.STATUS_PAID, ref);
            if (bookingId < 0) {
                Toast.makeText(this, getString(R.string.err_booking_failed), Toast.LENGTH_LONG).show();
                return;
            }
            db.insertNotification(userId, getString(R.string.notif_booked_title),
                    getString(R.string.notif_booked_msg, listing.name, checkIn, checkOut, ref));
            // Báo cho chủ nhà biết có đơn mới (hiện ở tab Hộp thư của họ)
            if (listing.hostId > 0 && listing.hostId != userId) {
                db.insertNotification(listing.hostId, getString(R.string.host_new_booking_title),
                        getString(R.string.host_new_booking_msg, listing.name, checkIn, checkOut, ref));
            }

            Intent i = new Intent(this, SuccessActivity.class);
            i.putExtra(Constants.EXTRA_REF, ref);
            i.putExtra(Constants.EXTRA_AMOUNT, total);
            startActivity(i);
            finish();
        });
    }

    private void showSummary() {
        ((TextView) findViewById(R.id.tvName)).setText(getString(R.string.confirm_name_price, listing.name, listing.price));
        ((android.widget.ImageView) findViewById(R.id.imgThumb)).setImageResource(
                getResources().getIdentifier(listing.image, "drawable", getPackageName()));
        String nightText = ViText.nights(nights);
        ((TextView) findViewById(R.id.tvTrip)).setText(getString(R.string.confirm_trip, checkIn, checkOut, nightText, guests));
        ((TextView) findViewById(R.id.tvPriceDetail)).setText(
                getString(R.string.confirm_price_detail, listing.price, nightText,
                        listing.price * nights, Constants.EXTRA_FEES, PricingUtil.money(total)));
    }

    // Đếm ngược 10 phút giữ chỗ; hết giờ thì thoát màn này
    private void startHoldTimer() {
        final TextView tvTimer = findViewById(R.id.tvTimer);
        holdTimer = new CountDownTimer(Constants.HOLD_MILLIS, 1000) {
            @Override public void onTick(long ms) {
                tvTimer.setText(getString(R.string.hold_remaining, ms / 60000, (ms / 1000) % 60));
            }
            @Override public void onFinish() {
                Toast.makeText(ConfirmActivity.this, getString(R.string.hold_expired), Toast.LENGTH_SHORT).show();
                finish();
            }
        }.start();
    }

    // Mã tham chiếu 14 chữ số như thiết kế (00000072697027)
    private String makeRefCode() {
        return String.format("%014d", (long) (new Random().nextDouble() * 1e13));
    }

    // Nhận ngày/khách mới từ SearchActivity, kiểm tra hợp lệ rồi tính lại tiền
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != Constants.REQ_SEARCH || resultCode != RESULT_OK || data == null) return;

        String newIn = data.getStringExtra(Constants.EXTRA_CHECK_IN);
        String newOut = data.getStringExtra(Constants.EXTRA_CHECK_OUT);
        int newGuests = data.getIntExtra(Constants.EXTRA_GUESTS, guests);

        if (newIn.compareTo(DateUtil.addDays(0)) < 0) {
            Toast.makeText(this, getString(R.string.err_checkin_past), Toast.LENGTH_SHORT).show();
            return;
        }
        if (newGuests > listing.guestsMax) {
            Toast.makeText(this, getString(R.string.err_max_guests, listing.guestsMax),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!db.isAvailable(listing.id, newIn, newOut)) {
            Toast.makeText(this, getString(R.string.err_new_date_booked), Toast.LENGTH_SHORT).show();
            return;
        }
        if (db.hasOverlappingBooking(userId, newIn, newOut)) {
            Toast.makeText(this, getString(R.string.err_overlap_new_date), Toast.LENGTH_SHORT).show();
            return;
        }
        checkIn = newIn;
        checkOut = newOut;
        guests = newGuests;
        nights = DateUtil.nights(checkIn, checkOut);
        total = PricingUtil.total(listing.price, nights);
        showSummary();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (holdTimer != null) holdTimer.cancel();  // nhớ huỷ timer khi Activity bị đóng (vòng đời)
    }
}
