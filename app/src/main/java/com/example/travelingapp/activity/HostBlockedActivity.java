package com.example.travelingapp.activity;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

// Lịch bận của 1 chỗ ở: chủ nhà chặn các khoảng ngày không nhận khách.
// Khoảng ngày bị chặn thì khách không đặt được và chỗ ở không hiện khi lọc theo ngày đó.
public class HostBlockedActivity extends AppCompatActivity {

    private DatabaseHelper db;
    private int hostId, listingId;
    private ListView lv;
    private TextView tvEmpty;
    private ArrayList<String[]> blocked = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_blocked);

        db = new DatabaseHelper(this);
        hostId = new SessionManager(this).getUserId();
        listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);

        // Chỉ chủ của chỗ ở này mới được mở lịch bận
        com.example.travelingapp.model.Listing l = db.getListing(listingId);
        if (l == null || l.hostId != hostId) {
            finish();
            return;
        }

        lv = findViewById(R.id.lvItems);
        tvEmpty = findViewById(R.id.tvEmpty);
        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnAddBlocked).setOnClickListener(v -> pickFrom());

        // Bấm 1 dòng -> hỏi xoá
        lv.setOnItemClickListener((parent, v, position, id) -> {
            final String[] row = blocked.get(position);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.blocked_remove_title)
                    .setMessage(getString(R.string.blocked_line, DateUtil.display(row[1]), DateUtil.display(row[2])))
                    .setPositiveButton(R.string.btn_delete, (d, w) -> {
                        db.removeBlockedDate(hostId, Integer.parseInt(row[0]));
                        loadData();
                    })
                    .setNegativeButton(R.string.otp_cancel, null)
                    .show();
        });
        loadData();
    }

    private void loadData() {
        blocked = db.getBlockedDates(listingId);
        ArrayList<String> lines = new ArrayList<>();
        for (String[] row : blocked) lines.add(getString(R.string.blocked_line, DateUtil.display(row[1]), DateUtil.display(row[2])));
        lv.setAdapter(new ArrayAdapter<>(this, R.layout.item_text_card, lines));
        tvEmpty.setVisibility(lines.isEmpty() ? View.VISIBLE : View.GONE);
    }

    // Chọn 2 ngày liên tiếp bằng DatePickerDialog (xem SearchActivity.pickDate)
    private void pickFrom() {
        Toast.makeText(this, R.string.blocked_pick_from, Toast.LENGTH_SHORT).show();
        showPicker(from -> {
            Toast.makeText(this, R.string.blocked_pick_to, Toast.LENGTH_SHORT).show();
            showPicker(to -> {
                boolean ok = db.addBlockedDate(hostId, listingId, from, to);
                Toast.makeText(this, ok ? R.string.blocked_added : R.string.blocked_conflict,
                        Toast.LENGTH_LONG).show();
                loadData();
            });
        });
    }

    private interface OnPicked { void run(String date); }

    private void showPicker(final OnPicked callback) {
        Calendar c = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(this, (view, year, month, day) ->
                callback.run(String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)),
                c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        dialog.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dialog.show();
    }
}
