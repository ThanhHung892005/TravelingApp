package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;


// Màn "Xác nhận và thanh toán": tính tiền, đếm ngược giữ chỗ, thanh toán MÔ PHỎNG, ghi đơn vào SQLite.
public class ConfirmActivity extends AppCompatActivity {

    private ApiClient api;
    private Listing listing;
    private String checkIn, checkOut;
    private int guests, nights, userId;
    private double total;
    private CountDownTimer holdTimer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_confirm);

        api = new ApiClient(this);

        final int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
        checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
        guests = getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1);
        nights = DateUtil.nights(checkIn, checkOut);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        // Tải chỗ ở từ server rồi mới hiện tóm tắt và bắt đầu giữ chỗ
        Net.run(this, () -> api.getListing(listingId), l -> {
            listing = l;
            total = PricingUtil.total(listing.price, nights);   // chỉ để HIỂN THỊ; số tiền thật do server tính
            showSummary();
            startHoldTimer();
        });

        // Sửa ngày/khách: mở lại SearchActivity (điền sẵn giá trị hiện tại) rồi nhận kết quả
        findViewById(R.id.btnEdit).setOnClickListener(v -> {
            Intent i = new Intent(this, SearchActivity.class);
            i.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            i.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            i.putExtra(Constants.EXTRA_GUESTS, guests);
            startActivityForResult(i, Constants.REQ_SEARCH);
        });
        // "Trả một phần trước" là chức năng giai đoạn 2: RadioButton đang bị vô hiệu hoá

        findViewById(R.id.btnBook).setOnClickListener(v -> book(v));
    }

    // Kết quả một lần bấm "Đặt": hoặc giá đã đổi (fresh), hoặc đơn đã tạo (booking)
    private static class BookResult {
        Listing fresh;
        Booking booking;
    }

    private void book(View btn) {
        if (listing == null) return;   // chưa tải xong
        btn.setEnabled(false);          // chống bấm đúp
        final int oldPrice = listing.price;
        Net.run(this, () -> {
            BookResult r = new BookResult();
            // Chủ nhà có thể vừa đổi giá trong lúc khách đang xem: báo và tính lại, không thu giá cũ
            Listing fresh = api.getListing(listing.id);
            if (fresh.price != oldPrice) {
                r.fresh = fresh;
                return r;
            }
            // Server kiểm tra lại mọi quy tắc (trùng ngày, sức chứa...) và tự tính tiền, trạng thái, mã đơn
            r.booking = api.createBooking(listing.id, checkIn, checkOut, guests);
            return r;
        }, r -> {
            if (r.fresh != null) {
                listing = r.fresh;
                total = PricingUtil.total(listing.price, nights);
                showSummary();
                btn.setEnabled(true);
                Toast.makeText(this, getString(R.string.err_price_changed), Toast.LENGTH_LONG).show();
                return;
            }
            Intent i = new Intent(this, SuccessActivity.class);
            i.putExtra(Constants.EXTRA_REF, r.booking.refCode);
            i.putExtra(Constants.EXTRA_AMOUNT, r.booking.total);
            startActivity(i);
            finish();
        }, e -> {
            btn.setEnabled(true);
            Net.defaultFail(this, e);   // lý do cụ thể từ server (kín ngày, trùng đơn khác...)
        });
    }

    private void showSummary() {
        ((TextView) findViewById(R.id.tvName)).setText(getString(R.string.confirm_name_price, listing.name, listing.price));
        ((android.widget.ImageView) findViewById(R.id.imgThumb)).setImageResource(
                getResources().getIdentifier(listing.image, "drawable", getPackageName()));
        String nightText = ViText.nights(nights);
        ((TextView) findViewById(R.id.tvTrip)).setText(getString(R.string.confirm_trip, DateUtil.display(checkIn), DateUtil.display(checkOut), nightText, guests));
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
        // Hỏi server ngày mới còn trống không (trùng đơn khác của chính mình thì lúc đặt server sẽ báo)
        Net.run(this, () -> api.isAvailable(listing.id, newIn, newOut), free -> {
            if (!free) {
                Toast.makeText(this, getString(R.string.err_new_date_booked), Toast.LENGTH_SHORT).show();
                return;
            }
            checkIn = newIn;
            checkOut = newOut;
            guests = newGuests;
            nights = DateUtil.nights(checkIn, checkOut);
            total = PricingUtil.total(listing.price, nights);
            showSummary();
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (holdTimer != null) holdTimer.cancel();  // nhớ huỷ timer khi Activity bị đóng (vòng đời)
    }
}
