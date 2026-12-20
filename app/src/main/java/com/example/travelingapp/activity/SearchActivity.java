package com.example.travelingapp.activity;

import android.app.DatePickerDialog;
import android.content.Context;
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
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.ViText;

import java.util.Calendar;
import java.util.Locale;

// Nhập địa điểm, ngày và số khách rồi trả lựa chọn về màn trước.
public class SearchActivity extends AppCompatActivity {
    private static final String EXTRA_MAX_GUESTS = "max_guests";
    private static final String EXTRA_MAX_ADULTS = "max_adults";
    private static final String EXTRA_MAX_CHILDREN = "max_children";

    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int adults = 1;      // tối thiểu 1 người lớn (sửa lỗi trong thiết kế: mặc định 0)
    private int children = 0;
    private int maxGuests, maxAdults, maxChildren;

    private EditText edQuery;
    private TextView tvAdults, tvChildren, tvNights;
    private Button btnCheckIn, btnCheckOut;
    private View adultMinus, adultPlus, childMinus, childPlus;

    public static Intent editTrip(Context context, Listing listing, String checkIn, String checkOut,
                                  int guests, int children) {
        return new Intent(context, SearchActivity.class)
                .putExtra(Constants.EXTRA_CHECK_IN, checkIn)
                .putExtra(Constants.EXTRA_CHECK_OUT, checkOut)
                .putExtra(Constants.EXTRA_GUESTS, guests)
                .putExtra(Constants.EXTRA_CHILDREN, children)
                .putExtra(EXTRA_MAX_GUESTS, listing.guestsMax)
                .putExtra(EXTRA_MAX_ADULTS, listing.maxAdults)
                .putExtra(EXTRA_MAX_CHILDREN, listing.maxChildren);
    }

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
        adultMinus = findViewById(R.id.btnAdultMinus);
        adultPlus = findViewById(R.id.btnAdultPlus);
        childMinus = findViewById(R.id.btnChildMinus);
        childPlus = findViewById(R.id.btnChildPlus);

        // Điền sẵn giá trị hiện tại. Mở từ trang chi tiết/thanh toán thì chỉ sửa ngày và khách
        boolean fullSearch = getIntent().getBooleanExtra(Constants.EXTRA_FULL_SEARCH, false);
        final boolean tripOnly = getIntent().hasExtra(Constants.EXTRA_CHECK_IN) && !fullSearch;
        Bundle trip = savedInstanceState != null ? savedInstanceState : getIntent().getExtras();
        maxGuests = getIntent().getIntExtra(EXTRA_MAX_GUESTS, Integer.MAX_VALUE);
        maxAdults = Math.min(maxGuests, getIntent().getIntExtra(EXTRA_MAX_ADULTS, maxGuests));
        maxChildren = Math.min(maxGuests - 1, getIntent().getIntExtra(EXTRA_MAX_CHILDREN, maxGuests - 1));
        if (trip != null) {
            checkIn = trip.getString(Constants.EXTRA_CHECK_IN, checkIn);
            checkOut = trip.getString(Constants.EXTRA_CHECK_OUT, checkOut);
            int initialChildren = Math.max(0, trip.getInt(Constants.EXTRA_CHILDREN));
            int initialAdults = Math.max(1, trip.getInt(Constants.EXTRA_GUESTS, 1) - initialChildren);
            adults = Math.min(initialAdults, maxAdults);
            children = Math.min(initialChildren, Math.min(maxChildren, maxGuests - adults));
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

        adultMinus.setOnClickListener(v -> { adults--; refreshGuestControls(); });
        adultPlus.setOnClickListener(v -> { adults++; refreshGuestControls(); });
        childMinus.setOnClickListener(v -> { children--; refreshGuestControls(); });
        childPlus.setOnClickListener(v -> { children++; refreshGuestControls(); });
        refreshGuestControls();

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
            TextView capacity = findViewById(R.id.tvGuestCapacity);
            capacity.setText(getString(R.string.trip_guest_capacity, maxGuests, maxAdults, maxChildren)
                    + "\n" + getString(R.string.trip_children_policy));
            capacity.setVisibility(View.VISIBLE);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString(Constants.EXTRA_CHECK_IN, checkIn);
        state.putString(Constants.EXTRA_CHECK_OUT, checkOut);
        state.putInt(Constants.EXTRA_GUESTS, adults + children);
        state.putInt(Constants.EXTRA_CHILDREN, children);
        super.onSaveInstanceState(state);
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
    }

    private void refreshGuestControls() {
        tvAdults.setText(String.valueOf(adults));
        tvChildren.setText(String.valueOf(children));
        boolean hasSpace = adults + children < maxGuests;
        setStepperEnabled(adultMinus, adults > 1);
        setStepperEnabled(adultPlus, hasSpace && adults < maxAdults);
        setStepperEnabled(childMinus, children > 0);
        setStepperEnabled(childPlus, hasSpace && children < maxChildren);
    }

    private void setStepperEnabled(View button, boolean enabled) {
        button.setEnabled(enabled);
        button.setAlpha(enabled ? 1f : 0.4f);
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
