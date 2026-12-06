package com.example.travelingapp.activity;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// 1 màn hình dùng chung cho 3 báo cáo của chủ nhà (chọn bằng extra report_mode):
//  bookings = đơn đặt vào chỗ của tôi, revenue = doanh thu theo tháng, reviews = đánh giá.
public class HostReportActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_report);

        DatabaseHelper db = new DatabaseHelper(this);
        int hostId = new SessionManager(this).getUserId();

        // Chỉ chủ nhà được xem báo cáo (kiểm tra theo vai trò thật trong DB)
        User me = db.getUser(hostId);
        if (me == null || !Constants.ROLE_HOST.equals(me.role)) {
            finish();
            return;
        }
        String mode = getIntent().getStringExtra(Constants.EXTRA_REPORT_MODE);
        if (mode == null) mode = Constants.REPORT_BOOKINGS;

        TextView tvHeader = findViewById(R.id.tvHeader);
        TextView tvSummary = findViewById(R.id.tvSummary);
        ListView lv = findViewById(R.id.lvItems);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        ArrayList<String> lines = new ArrayList<>();
        if (mode.equals(Constants.REPORT_REVENUE)) {
            tvHeader.setText(R.string.report_revenue_title);
            double total = 0;
            for (String[] row : db.getRevenueByMonth(hostId)) {
                double sum = Double.parseDouble(row[1]);
                total += sum;
                lines.add(getString(R.string.revenue_line, row[0], PricingUtil.money(sum), row[2]));
            }
            if (!lines.isEmpty()) {
                tvSummary.setText(getString(R.string.revenue_total, PricingUtil.money(total)));
                tvSummary.setVisibility(View.VISIBLE);
            }
        } else if (mode.equals(Constants.REPORT_REVIEWS)) {
            tvHeader.setText(R.string.report_reviews_title);
            for (Review r : db.getReviewsForHost(hostId)) {
                lines.add(getString(R.string.host_review_line, r.listingName, r.rating,
                        r.content, r.userName + " · " + r.createdAt));
            }
        } else {
            tvHeader.setText(R.string.report_bookings_title);
            for (Booking b : db.getBookingsForHost(hostId)) {
                lines.add(getString(R.string.host_booking_line, b.listingName, b.guestName, b.guests,
                        DateUtil.display(b.checkIn), DateUtil.display(b.checkOut), PricingUtil.money(b.total), ViText.bookingStatus(b.status)));
            }
        }
        if (lines.isEmpty()) lines.add(getString(R.string.report_empty));
        lv.setAdapter(new ArrayAdapter<>(this, R.layout.item_text_card, lines));
    }
}
