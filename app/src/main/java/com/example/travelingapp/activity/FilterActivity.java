package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.ViText;

// Màn bộ lọc: giá tối đa (SeekBar) + loại chỗ ở (RadioButton) + tiện nghi (CheckBox).
// Trả kết quả về màn trước bằng setResult.
public class FilterActivity extends AppCompatActivity {

    // 6 CheckBox và tên tiện nghi tương ứng (cùng thứ tự). Tên phải khớp dữ liệu trong cột amenities.
    private final int[] cbIds = {R.id.cbWifi, R.id.cbKitchen, R.id.cbPool,
            R.id.cbGym, R.id.cbOutdoor, R.id.cbGarden};
    private final String[] cbNames = {"Wifi", "Kitchen", "Pool", "Gym", "Outdoor space", "Garden"};

    // Loại hình, cùng giá trị lưu ở server; "" = mọi loại
    private final String[] categories = {"", "Beach", "Mountain", "Camping", "City", "Rural"};
    private Spinner spCategory;
    private SeekBar seekPrice;
    private TextView tvMaxPrice;
    private RadioGroup rgType;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_filter);

        seekPrice = findViewById(R.id.seekPrice);
        tvMaxPrice = findViewById(R.id.tvMaxPrice);
        rgType = findViewById(R.id.rgType);

        spCategory = findViewById(R.id.spFilterCategory);
        String[] labels = new String[categories.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = i == 0 ? getString(R.string.any) : ViText.category(categories[i]);
        }
        spCategory.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));

        seekPrice.setMax(250);        // giá tối đa 250 USD như thiết kế
        restoreCurrentFilter();       // hiển thị lại bộ lọc đang áp dụng
        showPrice();

        // Kéo SeekBar thì cập nhật số tiền hiển thị (xem DemoSeekBar.docx)
        seekPrice.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) { showPrice(); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });

        findViewById(R.id.btnClose).setOnClickListener(v -> finish());

        findViewById(R.id.btnClear).setOnClickListener(v -> {
            seekPrice.setProgress(250);
            spCategory.setSelection(0);
            rgType.check(R.id.rbAny);
            for (int id : cbIds) ((CheckBox) findViewById(id)).setChecked(false);
        });

        findViewById(R.id.btnApply).setOnClickListener(v -> {
            // Loại chỗ ở
            String type = "";
            int checked = rgType.getCheckedRadioButtonId();
            if (checked == R.id.rbEntire) type = "Entire place";
            else if (checked == R.id.rbPrivate) type = "Private room";
            else if (checked == R.id.rbDorm) type = "Dormitory";

            // Tiện nghi: ghép các ô được tick thành "Wifi,Pool"
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < cbIds.length; i++) {
                if (((CheckBox) findViewById(cbIds[i])).isChecked()) {
                    if (sb.length() > 0) sb.append(",");
                    sb.append(cbNames[i]);
                }
            }

            // 250 = không giới hạn giá (trả 0)
            int price = seekPrice.getProgress() >= 250 ? 0 : seekPrice.getProgress();

            Intent result = new Intent();
            result.putExtra(Constants.EXTRA_MAX_PRICE, price);
            result.putExtra(Constants.EXTRA_CATEGORY, categories[spCategory.getSelectedItemPosition()]);
            result.putExtra(Constants.EXTRA_TYPE, type);
            result.putExtra(Constants.EXTRA_AMENITIES, sb.toString());
            setResult(RESULT_OK, result);
            finish();
        });
    }

    // Đọc bộ lọc hiện tại do màn trước gửi sang để điền sẵn
    private void restoreCurrentFilter() {
        int price = getIntent().getIntExtra(Constants.EXTRA_MAX_PRICE, 0);
        seekPrice.setProgress(price > 0 ? price : 250);

        String category = getIntent().getStringExtra(Constants.EXTRA_CATEGORY);
        for (int i = 0; i < categories.length; i++) {
            if (categories[i].equals(category)) spCategory.setSelection(i);
        }

        String type = getIntent().getStringExtra(Constants.EXTRA_TYPE);
        if ("Entire place".equals(type)) rgType.check(R.id.rbEntire);
        else if ("Private room".equals(type)) rgType.check(R.id.rbPrivate);
        else if ("Dormitory".equals(type)) rgType.check(R.id.rbDorm);
        else rgType.check(R.id.rbAny);

        String amenities = getIntent().getStringExtra(Constants.EXTRA_AMENITIES);
        if (amenities != null && !amenities.isEmpty()) {
            for (int i = 0; i < cbIds.length; i++) {
                ((CheckBox) findViewById(cbIds[i])).setChecked(amenities.contains(cbNames[i]));
            }
        }
    }

    private void showPrice() {
        int p = seekPrice.getProgress();
        tvMaxPrice.setText(p >= 250 ? "Giá tối đa: không giới hạn" : "Giá tối đa: " + com.example.travelingapp.util.PricingUtil.money(p));
    }
}
