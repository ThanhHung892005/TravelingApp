package com.example.travelingapp.activity;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Review;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;

// 1 màn hình dùng chung cho 3 báo cáo của chủ nhà (chọn bằng extra report_mode):
//  bookings = đơn đặt vào chỗ của tôi, revenue = doanh thu theo tháng, reviews = đánh giá.
public class HostReportActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_report);

        final ApiClient api = new ApiClient(this);   // server chỉ cho chủ nhà xem báo cáo (403 nếu không phải)

        String modeExtra = getIntent().getStringExtra(Constants.EXTRA_REPORT_MODE);
        final String mode = modeExtra == null ? Constants.REPORT_BOOKINGS : modeExtra;

        TextView tvHeader = findViewById(R.id.tvHeader);
        TextView tvSummary = findViewById(R.id.tvSummary);
        ListView lv = findViewById(R.id.lvItems);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());

        if (mode.equals(Constants.REPORT_REVENUE)) tvHeader.setText(R.string.report_revenue_title);
        else if (mode.equals(Constants.REPORT_REVIEWS)) tvHeader.setText(R.string.report_reviews_title);
        else tvHeader.setText(R.string.report_bookings_title);

        Net.run(this, () -> {
            // Mỗi báo cáo được server dựng sẵn; ở đây chỉ đổi thành các dòng chữ để hiện
            ArrayList<String> lines = new ArrayList<>();
            double total = -1;
            ArrayList<Booking> bookings = new ArrayList<>();
            if (mode.equals(Constants.REPORT_REVENUE)) {
                total = 0;
                for (String[] row : api.getRevenueByMonth()) {
                    double sum = Double.parseDouble(row[1]);
                    total += sum;
                    lines.add(getString(R.string.revenue_line, row[0], PricingUtil.money(sum), row[2]));
                }
            } else if (mode.equals(Constants.REPORT_REVIEWS)) {
                for (Review r : api.getReviewsForHost()) {
                    lines.add(getString(R.string.host_review_line, r.listingName, r.rating,
                            r.content, r.userName + " · " + r.createdAt));
                }
            } else {
                bookings.addAll(api.getBookingsForHost());
                for (Booking b : bookings) {
                    lines.add(getString(R.string.host_booking_line, b.listingName, b.guestName, b.guests,
                            DateUtil.display(b.checkIn), DateUtil.display(b.checkOut),
                            PricingUtil.money(b.total), ViText.bookingStatus(b.status)));
                }
            }
            return new Object[]{lines, total, bookings};
        }, r -> {
            @SuppressWarnings("unchecked")
            ArrayList<String> lines = (ArrayList<String>) r[0];
            double total = (Double) r[1];
            if (total >= 0 && !lines.isEmpty()) {
                tvSummary.setText(getString(R.string.revenue_total, PricingUtil.money(total)));
                tvSummary.setVisibility(View.VISIBLE);
            }
            // Đơn đặt: chạm vào một đơn để nhắn cho khách của đơn đó
            @SuppressWarnings("unchecked")
            ArrayList<Booking> bookings = (ArrayList<Booking>) r[2];
            if (!bookings.isEmpty()) {
                tvSummary.setText("Chạm vào một đơn để nhắn cho khách.");
                tvSummary.setVisibility(View.VISIBLE);
                lv.setOnItemClickListener((parent, view, position, id) -> {
                    Booking b = bookings.get(position);
                    startActivity(ChatActivity.openHost(this, b.listingId, b.guestId));
                });
            }
            if (lines.isEmpty()) lines.add(getString(R.string.report_empty));
            lv.setAdapter(new ArrayAdapter<>(this, R.layout.item_text_card, lines));
        }, e -> {
            if (e.status == 403) finish();
            else Net.defaultFail(this, e);
        });
    }
}
