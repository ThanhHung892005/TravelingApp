package com.example.travelingapp.activity;

import android.animation.Animator;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

// Màn "Bạn muốn đi đâu?": gõ nơi muốn tìm, chọn vùng, ngày, số khách rồi TRẢ KẾT QUẢ về
// SearchFragment bằng setResult (xem ActivityForResult.pdf).
public class SearchActivity extends AppCompatActivity {

    private String location = "Anywhere";
    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int adults = 1;      // tối thiểu 1 người lớn (sửa lỗi trong thiết kế: mặc định 0)
    private int children = 0;

    // Giá trị lưu/lọc giữ tiếng Anh (khớp chuỗi địa điểm trong DB), hiển thị đổi qua ViText.region
    // App chỉ phục vụ trong Việt Nam: toàn quốc hoặc một trong 3 miền (server đổi miền thành danh sách thành phố)
    private static final String[] REGIONS = {"Anywhere", "North", "Central", "South"};
    private static final int[] REGION_ICONS = {
            R.drawable.ic_region_vietnam, R.drawable.ic_region_north,     // Toàn quốc = cờ; Bắc = núi
            R.drawable.ic_region_central, R.drawable.ic_region_south};    // Trung = biển; Nam = dừa, sông nước

    // Tìm gần đây lưu trong SharedPreferences (tối đa 5 cụm, mới nhất đứng đầu)
    private static final String PREFS_RECENT = "recent_search";
    private static final String KEY_RECENT = "list";
    private static final int MAX_RECENT = 5;

    private EditText edQuery;
    private TextView tvAdults, tvChildren, tvNights;
    private Button btnCheckIn, btnCheckOut;
    private LinearLayout boxRecent, rowRecent;
    private RegionAdapter regionAdapter;
    private final boolean[] tileShown = new boolean[REGIONS.length];
    private final ArrayList<Animator> loops = new ArrayList<>();   // animation lặp, dừng khi đóng màn
    private float density;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);
        density = getResources().getDisplayMetrics().density;

        edQuery = findViewById(R.id.edQuery);
        tvAdults = findViewById(R.id.tvAdults);
        tvChildren = findViewById(R.id.tvChildren);
        tvNights = findViewById(R.id.tvNights);
        btnCheckIn = findViewById(R.id.btnCheckIn);
        btnCheckOut = findViewById(R.id.btnCheckOut);
        boxRecent = findViewById(R.id.boxRecent);
        rowRecent = findViewById(R.id.rowRecent);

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
            location = getIntent().getStringExtra(Constants.EXTRA_LOCATION);
            edQuery.setText(getIntent().getStringExtra(Constants.EXTRA_QUERY));
            if (checkIn.compareTo(DateUtil.addDays(0)) < 0) {   // để app qua ngày: lấy lại mặc định
                checkIn = DateUtil.addDays(1);
                checkOut = DateUtil.addDays(2);
            }
        }

        // Chọn vùng: GridView 3 cột x 2 hàng (Mọi nơi, Việt Nam, Châu Á, Châu Âu, Mỹ, Châu Phi)
        regionAdapter = new RegionAdapter();
        GridView gridRegion = findViewById(R.id.gridRegion);
        gridRegion.setAdapter(regionAdapter);
        gridRegion.setOnItemClickListener((parent, view, position, id) -> {
            location = REGIONS[position];
            refresh();
            pop(view);   // ô vừa chọn nảy nhẹ
        });

        // Chọn ngày bằng DatePickerDialog
        btnCheckIn.setOnClickListener(v -> pickDate(true));
        btnCheckOut.setOnClickListener(v -> pickDate(false));

        // Số khách: nút +/-
        findViewById(R.id.btnAdultMinus).setOnClickListener(v -> { if (adults > 1) adults--; refresh(); });
        findViewById(R.id.btnAdultPlus).setOnClickListener(v -> { adults++; refresh(); });
        findViewById(R.id.btnChildMinus).setOnClickListener(v -> { if (children > 0) children--; refresh(); });
        findViewById(R.id.btnChildPlus).setOnClickListener(v -> { children++; refresh(); });

        findViewById(R.id.btnClose).setOnClickListener(v -> finish());
        findViewById(R.id.tvClearRecent).setOnClickListener(v -> {
            getSharedPreferences(PREFS_RECENT, Context.MODE_PRIVATE).edit().remove(KEY_RECENT).apply();
            showRecent();
        });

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

        showRecent();
        refresh();
        playIntro();

        // Mở từ trang chi tiết / thanh toán: chỉ đổi ngày và số khách, ẩn phần chọn nơi
        if (tripOnly) {
            edQuery.setVisibility(View.GONE);
            boxRecent.setVisibility(View.GONE);
            gridRegion.setVisibility(View.GONE);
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
        String query = edQuery.getText().toString().trim();
        if (!query.isEmpty()) saveRecent(query);
        Intent result = new Intent();
        result.putExtra(Constants.EXTRA_LOCATION, location);
        result.putExtra(Constants.EXTRA_QUERY, query);
        result.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
        result.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
        result.putExtra(Constants.EXTRA_GUESTS, adults + children);
        result.putExtra(Constants.EXTRA_CHILDREN, children);
        setResult(RESULT_OK, result);
        finish();
    }

    // ---------- Tìm gần đây ----------

    private ArrayList<String> loadRecent() {
        ArrayList<String> list = new ArrayList<>();
        String raw = getSharedPreferences(PREFS_RECENT, Context.MODE_PRIVATE).getString(KEY_RECENT, "");
        for (String s : raw.split("\\n")) if (!s.trim().isEmpty()) list.add(s.trim());
        return list;
    }

    private void saveRecent(String query) {
        ArrayList<String> list = loadRecent();
        list.remove(query);          // trùng thì đưa lên đầu
        list.add(0, query);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        getSharedPreferences(PREFS_RECENT, Context.MODE_PRIVATE).edit()
                .putString(KEY_RECENT, android.text.TextUtils.join("\n", list)).apply();
    }

    private void showRecent() {
        rowRecent.removeAllViews();
        ArrayList<String> list = loadRecent();
        boxRecent.setVisibility(list.isEmpty() ? View.GONE : View.VISIBLE);
        for (String s : list) {
            TextView chip = new TextView(this, null, 0, R.style.Chip);
            chip.setText(s);
            chip.setHeight((int) (32 * density));
            chip.setOnClickListener(v -> { edQuery.setText(s); edQuery.setSelection(s.length()); pop(v); });
            rowRecent.addView(chip);
        }
    }

    // ---------- Hiển thị ----------

    // Adapter cho GridView vùng: mỗi ô gồm 1 icon + 1 tên, ô đang chọn được tô nổi bật.
    private class RegionAdapter extends BaseAdapter {
        @Override public int getCount() { return REGIONS.length; }
        @Override public Object getItem(int position) { return REGIONS[position]; }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            if (convertView == null) {
                convertView = getLayoutInflater().inflate(R.layout.item_region, parent, false);
            }
            ImageView img = convertView.findViewById(R.id.imgRegion);
            TextView name = convertView.findViewById(R.id.tvRegionName);
            img.setImageResource(REGION_ICONS[position]);
            name.setText(ViText.region(REGIONS[position]));
            boolean selected = REGIONS[position].equals(location);
            convertView.setBackgroundResource(selected ? R.drawable.region_selected : R.drawable.region_tile);
            name.setTextColor(selected ? getColor(R.color.tv_accent) : getColor(R.color.tv_text));
            name.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            // Lần đầu hiện: từng ô trượt lên và hiện dần, lệch nhau một nhịp
            if (!tileShown[position]) {
                tileShown[position] = true;
                riseIn(convertView, 3 + position);
            }
            return convertView;
        }
    }

    private void refresh() {
        regionAdapter.notifyDataSetChanged();   // vẽ lại để ô đang chọn đổi màu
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
            pop(isCheckIn ? btnCheckIn : btnCheckOut);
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

    // ---------- Animation ----------

    private float dp(float v) { return v * density; }

    // Trượt lên + hiện dần, mỗi phần tử trễ hơn một chút
    private void riseIn(View v, int index) {
        v.setAlpha(0f);
        v.setTranslationY(dp(22));
        v.animate().alpha(1f).translationY(0f).setStartDelay(index * 70L).setDuration(380)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    // Nảy nhẹ khi chọn
    private void pop(View v) {
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(80).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(240)
                        .setInterpolator(new OvershootInterpolator(3f)).start()).start();
    }

    private void playIntro() {
        View[] blocks = {findViewById(R.id.tvTitle), edQuery, boxRecent};
        for (int i = 0; i < blocks.length; i++) {
            if (blocks[i].getVisibility() == View.VISIBLE) riseIn(blocks[i], i);
        }
        // Các khối bên dưới vào sau cụm ô vùng (6 ô, nhịp 3..8)
        View[] below = {findViewById(R.id.tvWhen), findViewById(R.id.rowDates), tvNights,
                findViewById(R.id.tvGuestsTitle), findViewById(R.id.rowAdults),
                findViewById(R.id.rowChildren), findViewById(R.id.btnSearch)};
        for (int i = 0; i < below.length; i++) riseIn(below[i], 9 + i);

        // Quầng sáng hoàng hôn thở chậm
        View glow = findViewById(R.id.glowTop);
        ObjectAnimator breathe = ObjectAnimator.ofPropertyValuesHolder(glow,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.15f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.15f),
                PropertyValuesHolder.ofFloat(View.ALPHA, 0.6f, 1f));
        breathe.setDuration(2600);
        breathe.setRepeatCount(ObjectAnimator.INFINITE);
        breathe.setRepeatMode(ObjectAnimator.REVERSE);
        breathe.setInterpolator(new AccelerateDecelerateInterpolator());
        breathe.start();
        loops.add(breathe);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        for (Animator a : loops) a.cancel();   // dừng animation lặp để không rò bộ nhớ
    }
}
