package com.example.travelingapp.activity;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.ViText;

import java.util.Calendar;
import java.util.Locale;

// Nhập địa điểm, ngày và số khách rồi trả lựa chọn về màn trước.
public class SearchActivity extends AppCompatActivity {

    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int adults = 1;      // tối thiểu 1 người lớn (sửa lỗi trong thiết kế: mặc định 0)
    private int children = 0;

    private EditText edQuery;
    private TextView tvAdults, tvChildren, tvNights;
    private Button btnCheckIn, btnCheckOut;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        edQuery = findViewById(R.id.edQuery);
        tvAdults = findViewById(R.id.tvAdults);
        tvChildren = findViewById(R.id.tvChildren);
        tvNights = findViewById(R.id.tvNights);
        btnCheckIn = findViewById(R.id.btnCheckIn);
        btnCheckOut = findViewById(R.id.btnCheckOut);

        // Điền sẵn giá trị hiện tại. Mở từ trang chi tiết/thanh toán thì chỉ sửa ngày và khách
        boolean fullSearch = getIntent().getBooleanExtra(Constants.EXTRA_FULL_SEARCH, false);
        final boolean tripOnly = getIntent().hasExtra(Constants.EXTRA_CHECK_IN) && !fullSearch;
        if (getIntent().hasExtra(Constants.EXTRA_CHECK_IN)) {
            checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
            checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
            children = getIntent().getIntExtra(Constants.EXTRA_CHILDREN, 0);
            adults = Math.max(1, getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1) - children);
        }
        if (fullSearch) {
            edQuery.setText(getIntent().getStringExtra(Constants.EXTRA_QUERY));
            if (checkIn.compareTo(DateUtil.addDays(0)) < 0) {   // để app qua ngày: lấy lại mặc định
                checkIn = DateUtil.addDays(1);
                checkOut = DateUtil.addDays(2);
            }
        }

        // Chọn ngày bằng DatePickerDialog
        btnCheckIn.setOnClickListener(v -> pickDate(true));
        btnCheckOut.setOnClickListener(v -> pickDate(false));

        // Số khách: nút +/-
        findViewById(R.id.btnAdultMinus).setOnClickListener(v -> { if (adults > 1) adults--; refresh(); });
        findViewById(R.id.btnAdultPlus).setOnClickListener(v -> { adults++; refresh(); });
        findViewById(R.id.btnChildMinus).setOnClickListener(v -> { if (children > 0) children--; refresh(); });
        findViewById(R.id.btnChildPlus).setOnClickListener(v -> { children++; refresh(); });

        findViewById(R.id.btnClose).setOnClickListener(v -> finish());

        // Nút Search: kiểm tra rồi trả kết quả về màn trước
        Button btnSearch = findViewById(R.id.btnSearch);
        btnSearch.setOnClickListener(v -> doSearch());
        // Bấm phím tìm kiếm trên bàn phím cũng như bấm nút
        edQuery.setOnEditorActionListener((tv, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                doSearch();
                return true;
            }
            return false;
        });

        refresh();

        // Mở từ trang chi tiết / thanh toán: chỉ đổi ngày và số khách, ẩn phần chọn nơi
        if (tripOnly) {
            edQuery.setVisibility(View.GONE);
            ((TextView) findViewById(R.id.tvTitle)).setText(R.string.change_trip_title);
            btnSearch.setText(R.string.btn_apply);
        }
    }

    private void doSearch() {
        if (checkIn.compareTo(DateUtil.addDays(0)) < 0) {   // "yyyy-MM-dd" so sánh chuỗi được
            Toast.makeText(this, getString(R.string.err_checkin_past), Toast.LENGTH_SHORT).show();
            return;
        }
        if (DateUtil.nights(checkIn, checkOut) <= 0) {
            Toast.makeText(this, getString(R.string.err_checkout_after), Toast.LENGTH_SHORT).show();
            return;
        }
        if (!HostUtil.isValidStay(checkIn, checkOut, DateUtil.addDays(0))) {
            Toast.makeText(this, getString(R.string.err_stay_limit,
                    Constants.MAX_NIGHTS, Constants.MAX_DAYS_AHEAD), Toast.LENGTH_LONG).show();
            return;
        }
        Intent result = new Intent();
        result.putExtra(Constants.EXTRA_QUERY, edQuery.getText().toString().trim());
        result.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
        result.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
        result.putExtra(Constants.EXTRA_GUESTS, adults + children);
        result.putExtra(Constants.EXTRA_CHILDREN, children);
        setResult(RESULT_OK, result);
        finish();
    }

    private void refresh() {
        setDateButton(btnCheckIn, getString(R.string.date_btn_in), checkIn);
        setDateButton(btnCheckOut, getString(R.string.date_btn_out), checkOut);
        int n = DateUtil.nights(checkIn, checkOut);
        if (n > 0) {
            tvNights.setText(ViText.nights(n));
            tvNights.setTextColor(getColor(R.color.tv_accent));
        } else {
            tvNights.setText(R.string.err_checkout_after);
            tvNights.setTextColor(getColor(R.color.tv_primary));
        }
        tvAdults.setText(String.valueOf(adults));
        tvChildren.setText(String.valueOf(children));
    }

    // Nút ngày hiện 2 dòng: nhãn nhỏ màu nhạt, ngày/tháng to màu vàng ("03/12")
    private void setDateButton(Button b, String label, String ymd) {
        String shown = ymd.length() >= 10 ? ymd.substring(8, 10) + "/" + ymd.substring(5, 7) : ymd;
        SpannableString sp = new SpannableString(label + "\n" + shown);
        sp.setSpan(new RelativeSizeSpan(0.8f), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(getColor(R.color.tv_hint)), 0, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new ForegroundColorSpan(getColor(R.color.tv_accent)), label.length() + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new StyleSpan(Typeface.BOLD), label.length() + 1, sp.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(sp);
    }

    private void pickDate(final boolean isCheckIn) {
        Calendar c = Calendar.getInstance();
        String current = isCheckIn ? checkIn : checkOut;   // mở lịch ở đúng ngày đang chọn
        c.set(Integer.parseInt(current.substring(0, 4)), Integer.parseInt(current.substring(5, 7)) - 1,
                Integer.parseInt(current.substring(8, 10)));
        DatePickerDialog dialog = new DatePickerDialog(this, (view, year, month, day) -> {
            // month bắt đầu từ 0 nên phải +1
            String picked = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
            if (isCheckIn) {
                checkIn = picked;
                // Nhận phòng dời tới sau ngày trả thì tự đẩy ngày trả thành hôm sau, đỡ phải chọn lại
                if (DateUtil.nights(checkIn, checkOut) <= 0) checkOut = nextDay(checkIn);
            } else {
                checkOut = picked;
            }
            refresh();
            Anim.pop(isCheckIn ? btnCheckIn : btnCheckOut);
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        // Không cho chọn ngày đã qua (trừ 1 giây để vẫn chọn được hôm nay)
        dialog.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dialog.show();
    }

    // "2026-12-31" -> "2027-01-01"
    private static String nextDay(String ymd) {
        try {
            Calendar c = Calendar.getInstance();
            c.set(Integer.parseInt(ymd.substring(0, 4)), Integer.parseInt(ymd.substring(5, 7)) - 1,
                    Integer.parseInt(ymd.substring(8, 10)));
            c.add(Calendar.DAY_OF_YEAR, 1);
            return String.format(Locale.US, "%04d-%02d-%02d", c.get(Calendar.YEAR),
                    c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        } catch (Exception e) {
            return ymd;
        }
    }

}
