package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.SessionManager;

import java.util.ArrayList;

// Trang chủ của chủ nhà: đăng chỗ ở, xem đơn / doanh thu / đánh giá và danh sách chỗ ở của mình.
public class HostHomeActivity extends AppCompatActivity {

    private DatabaseHelper db;
    private int userId;
    private ListView lv;
    private TextView tvEmpty;
    private ArrayList<Listing> listings = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_home);

        db = new DatabaseHelper(this);
        userId = new SessionManager(this).getUserId();

        // Chỉ chủ nhà được vào (kiểm tra theo vai trò thật trong DB)
        User me = db.getUser(userId);
        if (me == null || !Constants.ROLE_HOST.equals(me.role)) {
            finish();
            return;
        }

        lv = findViewById(R.id.lvItems);
        tvEmpty = findViewById(R.id.tvEmpty);

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnAddListing).setOnClickListener(v ->
                startActivity(new Intent(this, HostListingActivity.class)));
        findViewById(R.id.btnBookings).setOnClickListener(v -> openReport(Constants.REPORT_BOOKINGS));
        findViewById(R.id.btnRevenue).setOnClickListener(v -> openReport(Constants.REPORT_REVENUE));
        findViewById(R.id.btnReviews).setOnClickListener(v -> openReport(Constants.REPORT_REVIEWS));

        // Bấm 1 chỗ ở -> mở form sửa
        lv.setOnItemClickListener((parent, v, position, id) -> {
            Intent i = new Intent(this, HostListingActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, listings.get(position).id);
            startActivity(i);
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (lv == null) return;   // đã finish() ở onCreate
        listings = db.getListingsByHost(userId);
        ArrayList<String> lines = new ArrayList<>();
        for (Listing l : listings) {
            lines.add(getString(R.string.host_listing_line, l.name, l.price,
                    getString(l.hidden ? R.string.listing_hidden : R.string.listing_visible)));
        }
        lv.setAdapter(new ArrayAdapter<>(this, R.layout.item_text_card, lines));
        tvEmpty.setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void openReport(String mode) {
        Intent i = new Intent(this, HostReportActivity.class);
        i.putExtra(Constants.EXTRA_REPORT_MODE, mode);
        startActivity(i);
    }
}
