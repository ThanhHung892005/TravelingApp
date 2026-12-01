package com.example.travelingapp.activity;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.ViText;

import java.util.Calendar;
import java.util.Locale;

// Màn "Where to?": chọn nơi, ngày, số khách rồi TRẢ KẾT QUẢ về SearchFragment
// bằng setResult (xem ActivityForResult.pdf).
public class SearchActivity extends AppCompatActivity {

    private String location = "Anywhere";
    private String checkIn = DateUtil.addDays(1);
    private String checkOut = DateUtil.addDays(2);
    private int adults = 1;      // tối thiểu 1 người lớn (sửa lỗi trong thiết kế: mặc định 0)
    private int children = 0;

    private static final String[] REGIONS = {"Anywhere", "Europe", "Asia"};
    private static final int[] REGION_ICONS = {
            R.drawable.ic_region_anywhere, R.drawable.ic_region_europe, R.drawable.ic_region_asia};

    private TextView tvLocation, tvDates, tvAdults, tvChildren;
    private RegionAdapter regionAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        tvLocation = findViewById(R.id.tvLocation);
        tvDates = findViewById(R.id.tvDates);
        tvAdults = findViewById(R.id.tvAdults);
        tvChildren = findViewById(R.id.tvChildren);

        // Nếu được mở từ màn Confirm (để sửa ngày/khách) thì điền sẵn giá trị hiện tại
        if (getIntent().hasExtra(Constants.EXTRA_CHECK_IN)) {
            checkIn = getIntent().getStringExtra(Constants.EXTRA_CHECK_IN);
            checkOut = getIntent().getStringExtra(Constants.EXTRA_CHECK_OUT);
            adults = Math.max(1, getIntent().getIntExtra(Constants.EXTRA_GUESTS, 1));
        }

        // Chọn nơi: GridView 3 ô ảnh (Anywhere / Europe / Asia) theo thiết kế
        regionAdapter = new RegionAdapter();
        GridView gridRegion = findViewById(R.id.gridRegion);
        gridRegion.setAdapter(regionAdapter);
        gridRegion.setOnItemClickListener((parent, view, position, id) -> {
            location = REGIONS[position];
            refresh();
        });

        // Chọn ngày bằng DatePickerDialog
        findViewById(R.id.btnCheckIn).setOnClickListener(v -> pickDate(true));
        findViewById(R.id.btnCheckOut).setOnClickListener(v -> pickDate(false));

        // Số khách: nút +/-
        findViewById(R.id.btnAdultMinus).setOnClickListener(v -> { if (adults > 1) adults--; refresh(); });
        findViewById(R.id.btnAdultPlus).setOnClickListener(v -> { adults++; refresh(); });
        findViewById(R.id.btnChildMinus).setOnClickListener(v -> { if (children > 0) children--; refresh(); });
        findViewById(R.id.btnChildPlus).setOnClickListener(v -> { children++; refresh(); });

        findViewById(R.id.btnClose).setOnClickListener(v -> finish());

        // Nút Search: kiểm tra rồi trả kết quả về màn trước
        Button btnSearch = findViewById(R.id.btnSearch);
        btnSearch.setOnClickListener(v -> {
            if (checkIn.compareTo(DateUtil.addDays(0)) < 0) {   // "yyyy-MM-dd" so sánh chuỗi được
                Toast.makeText(this, getString(R.string.err_checkin_past), Toast.LENGTH_SHORT).show();
                return;
            }
            if (DateUtil.nights(checkIn, checkOut) <= 0) {
                Toast.makeText(this, getString(R.string.err_checkout_after), Toast.LENGTH_SHORT).show();
                return;
            }
            Intent result = new Intent();
            result.putExtra(Constants.EXTRA_LOCATION, location);
            result.putExtra(Constants.EXTRA_CHECK_IN, checkIn);
            result.putExtra(Constants.EXTRA_CHECK_OUT, checkOut);
            result.putExtra(Constants.EXTRA_GUESTS, adults + children);
            setResult(RESULT_OK, result);
            finish();
        });

        refresh();
    }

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
            convertView.setBackgroundResource(selected ? R.drawable.region_selected : R.drawable.edit_rounded);
            return convertView;
        }
    }

    private void refresh() {
        regionAdapter.notifyDataSetChanged();   // vẽ lại để ô đang chọn đổi màu
        tvLocation.setText(getString(R.string.search_location, ViText.region(location)));
        tvDates.setText(checkIn + " → " + checkOut);
        tvAdults.setText(String.valueOf(adults));
        tvChildren.setText(String.valueOf(children));
    }

    private void pickDate(final boolean isCheckIn) {
        Calendar c = Calendar.getInstance();
        DatePickerDialog dialog = new DatePickerDialog(this, (view, year, month, day) -> {
            // month bắt đầu từ 0 nên phải +1
            String picked = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day);
            if (isCheckIn) checkIn = picked; else checkOut = picked;
            refresh();
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH));
        // Không cho chọn ngày đã qua (trừ 1 giây để vẫn chọn được hôm nay)
        dialog.getDatePicker().setMinDate(System.currentTimeMillis() - 1000);
        dialog.show();
    }
}
