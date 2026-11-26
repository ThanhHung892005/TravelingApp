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

import java.util.Random;

// Màn "Confirm and pay": tính tiền, đếm ngược giữ chỗ, thanh toán MÔ PHỎNG, ghi đơn vào SQLite.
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
        // "Pay a part now" là chức năng giai đoạn 2: RadioButton đang bị vô hiệu hoá

        findViewById(R.id.btnBook).setOnClickListener(v -> {
            // Kiểm tra lại lần cuối vì có thể người khác vừa đặt
            if (!db.isAvailable(listing.id, checkIn, checkOut)) {
                Toast.makeText(this, "Ngày này vừa có người đặt", Toast.LENGTH_SHORT).show();
                return;
            }
            if (db.hasOverlappingBooking(userId, checkIn, checkOut)) {
                Toast.makeText(this, "Bạn đã có đơn khác trùng ngày này", Toast.LENGTH_SHORT).show();
                return;
            }
            String ref = makeRefCode();
            db.insertBooking(userId, listing.id, checkIn, checkOut, guests,
                    total, Constants.STATUS_PAID, ref);
            db.insertNotification(userId, "Đặt phòng thành công",
                    listing.name + " (" + checkIn + " → " + checkOut + "), mã " + ref);

            Intent i = new Intent(this, SuccessActivity.class);
            i.putExtra(Constants.EXTRA_REF, ref);
            i.putExtra(Constants.EXTRA_AMOUNT, total);
            startActivity(i);
            finish();
        });
    }

    private void showSummary() {
        ((TextView) findViewById(R.id.tvName)).setText(listing.name + "  ($" + listing.price + "/night)");
        String nightText = nights + (nights == 1 ? " night" : " nights");
        ((TextView) findViewById(R.id.tvTrip)).setText("Dates: " + checkIn + " → " + checkOut
                + " (" + nightText + ")\nGuests: " + guests);
        ((TextView) findViewById(R.id.tvPriceDetail)).setText(
                "$" + listing.price + " x " + nightText + " = $" + (listing.price * nights)
                        + "\nKayak + parking fee: $" + Constants.EXTRA_FEES
                        + "\nTotal (USD): " + PricingUtil.money(total));
    }

    // Đếm ngược 10 phút giữ chỗ; hết giờ thì thoát màn này
    private void startHoldTimer() {
        final TextView tvTimer = findViewById(R.id.tvTimer);
        holdTimer = new CountDownTimer(Constants.HOLD_MILLIS, 1000) {
            @Override public void onTick(long ms) {
                tvTimer.setText("Giữ chỗ còn " + (ms / 60000) + ":" + String.format("%02d", (ms / 1000) % 60));
            }
            @Override public void onFinish() {
                Toast.makeText(ConfirmActivity.this, "Hết thời gian giữ chỗ", Toast.LENGTH_SHORT).show();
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
            Toast.makeText(this, "Ngày nhận phòng không được ở quá khứ", Toast.LENGTH_SHORT).show();
            return;
        }
        if (newGuests > listing.guestsMax) {
            Toast.makeText(this, "Chỗ này chỉ chứa tối đa " + listing.guestsMax + " khách",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (!db.isAvailable(listing.id, newIn, newOut)) {
            Toast.makeText(this, "Ngày mới đã có người đặt", Toast.LENGTH_SHORT).show();
            return;
        }
        if (db.hasOverlappingBooking(userId, newIn, newOut)) {
            Toast.makeText(this, "Bạn đã có đơn khác trùng ngày mới", Toast.LENGTH_SHORT).show();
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
