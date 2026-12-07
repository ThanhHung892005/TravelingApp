package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.ViText;

import java.util.ArrayList;
import java.util.Random;

// Form đăng chỗ ở mới (không có extra listing_id) hoặc sửa chỗ ở có sẵn (có extra listing_id).
// Có thể ẩn / hiện chỗ ở và mở lịch bận khi đang sửa.
public class HostListingActivity extends AppCompatActivity {

    // Giá trị lưu trong DB giữ tiếng Anh (để lọc), chữ hiển thị là tiếng Việt qua ViText
    // Phần đuôi của location; Việt Nam lồng trong Châu Á nên lọc "Châu Á" vẫn thấy
    private static final String[] REGIONS = {"Vietnam, Asia", "Asia", "Europe", "USA", "Africa"};
    private static final String[] REGION_LABELS = {"Việt Nam", "Châu Á", "Châu Âu", "Mỹ", "Châu Phi"};
    private static final String[] CATEGORIES = {"Beach", "Mountain", "Camping"};
    private static final String[] TYPES = {"Entire place", "Private room", "Dormitory"};
    private static final String[] AMENITIES = {"Wifi", "Kitchen", "Pool", "Gym", "Outdoor space",
            "Garden", "Washer", "Iron", "Hair dryer", "Fireplace", "BBQ", "Kayak"};

    private ApiClient api;
    private Listing editing;   // null = đang đăng mới

    private EditText edName, edCity, edPrice, edBedrooms, edBeds, edBaths, edGuestsMax, edDesc;
    private Spinner spRegion, spCategory, spType;
    private final ArrayList<CheckBox> amenityBoxes = new ArrayList<>();
    private Button btnToggleHidden;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_host_listing);

        api = new ApiClient(this);   // server chỉ cho chủ nhà tạo/sửa chỗ ở của chính mình

        edName = findViewById(R.id.edName);
        edCity = findViewById(R.id.edCity);
        edPrice = findViewById(R.id.edPrice);
        edBedrooms = findViewById(R.id.edBedrooms);
        edBeds = findViewById(R.id.edBeds);
        edBaths = findViewById(R.id.edBaths);
        edGuestsMax = findViewById(R.id.edGuestsMax);
        edDesc = findViewById(R.id.edDesc);
        spRegion = findViewById(R.id.spRegion);
        spCategory = findViewById(R.id.spCategory);
        spType = findViewById(R.id.spType);
        btnToggleHidden = findViewById(R.id.btnToggleHidden);

        spRegion.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, REGION_LABELS));
        spCategory.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, viLabels(CATEGORIES, true)));
        spType.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, viLabels(TYPES, false)));

        // Mỗi tiện nghi là 1 CheckBox
        LinearLayout layoutAmenities = findViewById(R.id.layoutAmenities);
        for (String a : AMENITIES) {
            CheckBox cb = new CheckBox(this);
            cb.setText(ViText.amenity(a));
            layoutAmenities.addView(cb);
            amenityBoxes.add(cb);
        }

        findViewById(R.id.btnBack).setOnClickListener(v -> finish());
        findViewById(R.id.btnSave).setOnClickListener(v -> save());

        // Chế độ sửa: nạp dữ liệu và chỉ cho sửa chỗ ở của chính mình
        int listingId = getIntent().getIntExtra(Constants.EXTRA_LISTING_ID, -1);
        TextView tvTitle = findViewById(R.id.tvTitle);
        if (listingId != -1) {
            tvTitle.setText(R.string.host_listing_edit);
            // Tải chỗ ở của mình từ server (danh sách của chủ nhà gồm cả chỗ đang ẩn)
            Net.run(this, () -> {
                for (Listing l : api.getListingsByHost()) if (l.id == listingId) return l;
                return null;
            }, l -> {
                if (l == null) {   // không phải chỗ ở của mình
                    finish();
                    return;
                }
                editing = l;
                fillForm(editing);
                setupEditButtons();
            }, e -> {
                Net.defaultFail(this, e);
                finish();
            });
        } else {
            tvTitle.setText(R.string.host_listing_new);
        }
    }

    private String[] viLabels(String[] values, boolean category) {
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = category ? ViText.category(values[i]) : ViText.type(values[i]);
        }
        return out;
    }

    private static int indexOf(String[] arr, String value) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(value)) return i;
        return 0;
    }

    // location lưu dạng "Thành phố, Quốc gia, Khu vực" (khu vực là từ cuối để lọc "Where to?")
    private void fillForm(Listing l) {
        edName.setText(l.name);
        String city = l.location;
        int region = 1;   // không khớp vùng nào thì để Châu Á
        for (int i = 0; i < REGIONS.length; i++) {
            if (l.location.endsWith(", " + REGIONS[i])) {
                city = l.location.substring(0, l.location.length() - REGIONS[i].length() - 2);
                region = i;
                break;
            }
        }
        edCity.setText(city);
        spRegion.setSelection(region);
        spCategory.setSelection(indexOf(CATEGORIES, l.category));
        spType.setSelection(indexOf(TYPES, l.type));
        edPrice.setText(String.valueOf(l.price));
        edBedrooms.setText(String.valueOf(l.bedrooms));
        edBeds.setText(String.valueOf(l.beds));
        edBaths.setText(String.valueOf(l.baths));
        edGuestsMax.setText(String.valueOf(l.guestsMax));
        edDesc.setText(l.description);
        for (int i = 0; i < AMENITIES.length; i++) {
            amenityBoxes.get(i).setChecked(("," + l.amenities.replace(" ", "") + ",")
                    .contains("," + AMENITIES[i].replace(" ", "") + ","));
        }
    }

    private void setupEditButtons() {
        Button btnBlocked = findViewById(R.id.btnBlocked);
        btnBlocked.setVisibility(View.VISIBLE);
        btnBlocked.setOnClickListener(v -> {
            Intent i = new Intent(this, HostBlockedActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, editing.id);
            startActivity(i);
        });

        btnToggleHidden.setVisibility(View.VISIBLE);
        refreshHiddenButton();
        btnToggleHidden.setOnClickListener(v -> {
            final boolean hide = !editing.hidden;
            Net.run(this, () -> {
                api.setListingHidden(editing.id, hide);
                return true;
            }, ok -> {
                editing.hidden = hide;
                refreshHiddenButton();
                Toast.makeText(this, hide ? R.string.listing_now_hidden : R.string.listing_now_visible,
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void refreshHiddenButton() {
        btnToggleHidden.setText(editing.hidden ? R.string.listing_show : R.string.listing_hide);
    }

    private static int toInt(EditText ed) {
        try {
            return Integer.parseInt(ed.getText().toString().trim());
        } catch (NumberFormatException e) {
            return -1;   // ô trống hoặc không phải số -> coi là không hợp lệ
        }
    }

    private void showError(EditText field, int messageRes) {
        field.setError(getString(messageRes));
        field.requestFocus();
    }

    private void save() {
        String name = edName.getText().toString().trim();
        String city = edCity.getText().toString().trim();
        String desc = edDesc.getText().toString().trim();
        int price = toInt(edPrice), bedrooms = toInt(edBedrooms), beds = toInt(edBeds);
        int baths = toInt(edBaths), guestsMax = toInt(edGuestsMax);

        // Kiểm tra từng ô, lỗi hiện đúng ô đó
        if (!HostUtil.isValidListingName(name)) { showError(edName, R.string.err_listing_name); return; }
        if (city.length() < 2) { showError(edCity, R.string.err_city); return; }
        if (!HostUtil.isValidPrice(price)) { showError(edPrice, R.string.err_price); return; }
        if (!HostUtil.isValidCount(bedrooms)) { showError(edBedrooms, R.string.err_count); return; }
        if (!HostUtil.isValidCount(beds)) { showError(edBeds, R.string.err_count); return; }
        if (!HostUtil.isValidCount(baths)) { showError(edBaths, R.string.err_count); return; }
        if (!HostUtil.isValidGuests(guestsMax)) { showError(edGuestsMax, R.string.err_guests_max); return; }
        if (!HostUtil.isValidDescription(desc)) { showError(edDesc, R.string.err_listing_desc); return; }

        String location = city + ", " + REGIONS[spRegion.getSelectedItemPosition()];
        String category = CATEGORIES[spCategory.getSelectedItemPosition()];
        String type = TYPES[spType.getSelectedItemPosition()];
        StringBuilder amenities = new StringBuilder();
        for (int i = 0; i < AMENITIES.length; i++) {
            if (amenityBoxes.get(i).isChecked()) {
                if (amenities.length() > 0) amenities.append(",");
                amenities.append(AMENITIES[i]);
            }
        }

        final String loc = location, cat = category, ty = type, am = amenities.toString();
        final String image = editing == null ? "room" + (1 + new Random().nextInt(5))   // dùng lại 5 ảnh có sẵn
                : editing.image;
        findViewById(R.id.btnSave).setEnabled(false);   // chống bấm đúp
        Net.run(this, () -> {
            // Server kiểm tra lại mọi trường (giá, số khách, danh mục...) và quyền chủ nhà
            if (editing == null) {
                return api.insertListing(name, loc, cat, ty, price, bedrooms, beds, baths, guestsMax, image, desc, am);
            }
            return api.updateListing(editing.id, name, loc, cat, ty, price, bedrooms, beds, baths, guestsMax,
                    image, desc, am);
        }, saved -> {
            Toast.makeText(this, R.string.listing_saved, Toast.LENGTH_SHORT).show();
            finish();
        }, e -> {
            findViewById(R.id.btnSave).setEnabled(true);
            Toast.makeText(this, e.status == 0 ? e.getMessage() : getString(R.string.listing_save_failed)
                    + "\n" + e.getMessage(), Toast.LENGTH_LONG).show();
        });
    }
}
