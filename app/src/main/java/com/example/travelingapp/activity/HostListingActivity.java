package com.example.travelingapp.activity;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.HostUtil;
import com.example.travelingapp.util.Images;
import com.example.travelingapp.util.ViText;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;

// Form đăng chỗ ở mới (không có extra listing_id) hoặc sửa chỗ ở có sẵn (có extra listing_id).
// Có thể ẩn / hiện chỗ ở và mở lịch bận khi đang sửa.
public class HostListingActivity extends AppCompatActivity {

    // Giá trị lưu trong DB giữ tiếng Anh (để lọc), chữ hiển thị là tiếng Việt qua ViText
    // Phần đuôi của location; app chỉ hiện chỗ ở trong Việt Nam nên chỉ còn một lựa chọn
    private static final String[] REGIONS = {"Vietnam, Asia"};
    private static final String[] REGION_LABELS = {"Việt Nam"};
    private static final String[] CATEGORIES = {"Beach", "Mountain", "Camping", "City", "Rural"};
    private static final String[] TYPES = {"Entire place", "Private room", "Dormitory"};
    private static final String[] AMENITIES = {"Wifi", "Kitchen", "Pool", "Gym", "Outdoor space",
            "Garden", "Washer", "Iron", "Hair dryer", "Fireplace", "BBQ", "Kayak"};

    private ApiClient api;
    private Listing editing;   // null = đang đăng mới

    private EditText edName, edCity, edPrice, edBedrooms, edBeds, edBaths, edAdults, edChildren, edDesc, edAmenityOther, edAddress, edCoordinates;
    private ImageView imgMain;
    private LinearLayout layoutExtra;
    // Ảnh đã có là tên ("room1", "img:5"); ảnh mới chọn là "content://..." và được tải lên khi bấm Lưu
    private String mainImage = "";
    private final ArrayList<String> extraImages = new ArrayList<>();
    private final HashMap<String, Bitmap> thumbs = new HashMap<>();   // ảnh thu nhỏ của ảnh vừa chọn

    private final ActivityResultLauncher<String[]> pickMain = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri == null) return;
                mainImage = uri.toString();
                renderImages();
            });
    private final ActivityResultLauncher<String[]> pickExtra = registerForActivityResult(
            new ActivityResultContracts.OpenMultipleDocuments(), uris -> {
                // Nối vào cuối danh sách: ảnh thêm trước hiện trước
                for (Uri uri : uris) extraImages.add(uri.toString());
                renderImages();
            });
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
        edAdults = findViewById(R.id.edAdults);
        edChildren = findViewById(R.id.edChildren);
        edAmenityOther = findViewById(R.id.edAmenityOther);
        edAddress = findViewById(R.id.edAddress);
        edCoordinates = findViewById(R.id.edCoordinates);
        imgMain = findViewById(R.id.imgMain);
        layoutExtra = findViewById(R.id.layoutExtraImages);
        String[] types = {"image/jpeg", "image/png"};
        findViewById(R.id.btnMainImage).setOnClickListener(v -> pickMain.launch(types));
        findViewById(R.id.btnExtraImages).setOnClickListener(v -> pickExtra.launch(types));
        if (savedInstanceState != null) {
            mainImage = savedInstanceState.getString("main", "");
            extraImages.addAll(savedInstanceState.getStringArrayList("extra"));
        }
        renderImages();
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
                if (savedInstanceState == null) fillForm(editing);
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
        int region = 0;   // không khớp vùng nào thì để Việt Nam
        for (int i = 0; i < REGIONS.length; i++) {
            if (l.location.endsWith(", " + REGIONS[i])) {
                city = l.location.substring(0, l.location.length() - REGIONS[i].length() - 2);
                region = i;
                break;
            }
        }
        edCity.setText(city);
        edAddress.setText(l.address);
        edCoordinates.setText(l.coordinates);
        spRegion.setSelection(region);
        spCategory.setSelection(indexOf(CATEGORIES, l.category));
        spType.setSelection(indexOf(TYPES, l.type));
        edPrice.setText(String.valueOf(l.price));
        edBedrooms.setText(String.valueOf(l.bedrooms));
        edBeds.setText(String.valueOf(l.beds));
        edBaths.setText(String.valueOf(l.baths));
        edAdults.setText(String.valueOf(l.maxAdults));
        edChildren.setText(String.valueOf(l.maxChildren));
        mainImage = l.image;
        extraImages.clear();
        for (String name : l.galleryImages.split(",")) if (!name.isEmpty()) extraImages.add(name);
        renderImages();
        edDesc.setText(l.description);
        for (int i = 0; i < AMENITIES.length; i++) {
            amenityBoxes.get(i).setChecked(("," + l.amenities.replace(" ", "") + ",")
                    .contains("," + AMENITIES[i].replace(" ", "") + ","));
        }
        // Tiện nghi tự nhập (không có trong danh sách ô tick)
        StringBuilder other = new StringBuilder();
        for (String a : l.amenities.split(",")) {
            if (a.trim().isEmpty() || Arrays.asList(AMENITIES).contains(a.trim())) continue;
            if (other.length() > 0) other.append(", ");
            other.append(a.trim());
        }
        edAmenityOther.setText(other);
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
        int baths = toInt(edBaths), adults = toInt(edAdults), children = toInt(edChildren);
        boolean keepSharedCapacity = editing != null && editing.sharedGuestCapacity
                && adults == editing.maxAdults && children == editing.maxChildren;
        int totalGuests = keepSharedCapacity ? editing.guestsMax : adults + children;

        // Kiểm tra từng ô, lỗi hiện đúng ô đó
        if (!HostUtil.isValidListingName(name)) { showError(edName, R.string.err_listing_name); return; }
        if (city.length() < 2) { showError(edCity, R.string.err_city); return; }
        String address = edAddress.getText().toString().trim();
        if (!HostUtil.isValidListingAddress(address)) { showError(edAddress, R.string.err_listing_address); return; }
        String coordinates = HostUtil.parseCoordinates(edCoordinates.getText().toString());
        if (coordinates == null) { showError(edCoordinates, R.string.err_coordinates); return; }
        if (!HostUtil.isValidPrice(price)) { showError(edPrice, R.string.err_price); return; }
        if (!HostUtil.isValidCount(bedrooms)) { showError(edBedrooms, R.string.err_count); return; }
        if (!HostUtil.isValidCount(beds)) { showError(edBeds, R.string.err_count); return; }
        if (!HostUtil.isValidCount(baths)) { showError(edBaths, R.string.err_count); return; }
        if (adults < 1 || !HostUtil.isValidGuests(adults)) { showError(edAdults, R.string.err_max_adults); return; }
        if (children < 0 || !HostUtil.isValidGuests(totalGuests)) { showError(edChildren, R.string.err_max_children); return; }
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

        // Thêm tiện nghi tự nhập, bỏ ô trống và tên trùng
        for (String part : edAmenityOther.getText().toString().split(",")) {
            String a = part.trim();
            if (a.isEmpty() || ("," + amenities + ",").toLowerCase().contains("," + a.toLowerCase() + ",")) continue;
            if (amenities.length() > 0) amenities.append(",");
            amenities.append(a);
        }
        if (amenities.length() > 500) { showError(edAmenityOther, R.string.err_amenities); return; }
        if (mainImage.isEmpty()) {
            Toast.makeText(this, R.string.err_main_image, Toast.LENGTH_LONG).show();
            return;
        }

        Listing l = new Listing();
        l.id = editing == null ? 0 : editing.id;
        l.name = name;
        l.location = location;
        l.address = address;
        l.coordinates = coordinates;
        l.category = category;
        l.type = type;
        l.price = price;
        l.bedrooms = bedrooms;
        l.beds = beds;
        l.baths = baths;
        l.maxAdults = adults;
        l.maxChildren = children;
        l.guestsMax = totalGuests;
        l.sharedGuestCapacity = keepSharedCapacity;
        l.description = desc;
        l.amenities = amenities.toString();
        final String main = mainImage;
        final ArrayList<String> extra = new ArrayList<>(extraImages);
        findViewById(R.id.btnSave).setEnabled(false);   // chống bấm đúp
        Net.run(this, () -> {
            // Tải ảnh mới lên trước, rồi lưu chỗ ở; server kiểm tra lại mọi trường và quyền chủ nhà
            l.image = upload(main);
            StringBuilder gallery = new StringBuilder();
            for (String ref : extra) {
                if (gallery.length() > 0) gallery.append(",");
                gallery.append(upload(ref));
            }
            l.galleryImages = gallery.toString();
            return api.saveListing(l);
        }, saved -> {
            Toast.makeText(this, R.string.listing_saved, Toast.LENGTH_SHORT).show();
            finish();
        }, e -> {
            findViewById(R.id.btnSave).setEnabled(true);
            Toast.makeText(this, e.status == 0 ? e.getMessage() : getString(R.string.listing_save_failed)
                    + "\n" + e.getMessage(), Toast.LENGTH_LONG).show();
        });
    }

    // Ảnh đã có tên thì giữ nguyên; ảnh vừa chọn thì thu nhỏ (cạnh dài tối đa ~1280px) rồi tải lên
    private String upload(String ref) throws IOException {
        if (!ref.startsWith("content:")) return ref;
        Bitmap bitmap = decode(Uri.parse(ref), 1280);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (bitmap == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)) {
            throw new ApiException(0, "Không đọc được ảnh");
        }
        return api.uploadImage(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP));
    }

    // Đọc ảnh trong máy, thu nhỏ cạnh dài còn tối đa maxSide và xoay đúng chiều chụp
    private Bitmap decode(Uri uri, int maxSide) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        int size = Math.max(options.outWidth, options.outHeight);
        options.inSampleSize = 1;
        while (size / options.inSampleSize > maxSide) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(in, null, options);
        }
        if (bitmap == null) return null;
        int orientation;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            orientation = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        }
        int degrees = orientation == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                : orientation == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                : orientation == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
        if (degrees == 0) return bitmap;
        Matrix matrix = new Matrix();
        matrix.postRotate(degrees);
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
    }

    private void renderImages() {
        showImage(imgMain, mainImage, 1280);
        imgMain.setVisibility(mainImage.isEmpty() ? View.GONE : View.VISIBLE);
        layoutExtra.removeAllViews();
        int side = Math.round(96 * getResources().getDisplayMetrics().density);
        for (int i = 0; i < extraImages.size(); i++) {
            final int index = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setContentDescription("Bỏ ảnh phụ " + (i + 1));
            showImage(thumb, extraImages.get(i), 256);
            thumb.setOnClickListener(v -> {
                extraImages.remove(index);
                renderImages();
            });
            item.addView(thumb, side, side);
            TextView number = new TextView(this);   // số thứ tự ảnh sẽ hiện
            number.setText(String.valueOf(i + 1));
            number.setGravity(Gravity.CENTER);
            item.addView(number, side, LinearLayout.LayoutParams.WRAP_CONTENT);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(side, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMarginEnd(side / 12);
            layoutExtra.addView(item, params);
        }
    }

    private void showImage(ImageView view, String ref, int maxSide) {
        if (!ref.startsWith("content:")) {
            Images.show(view, ref);
            return;
        }
        // Không dùng setImageURI: ảnh gốc rất lớn, chọn nhiều ảnh sẽ hết bộ nhớ
        String key = maxSide + ":" + ref;
        Bitmap bitmap = thumbs.get(key);
        if (bitmap == null) {
            try {
                bitmap = decode(Uri.parse(ref), maxSide);
            } catch (IOException | SecurityException e) {
                bitmap = null;
            }
            if (bitmap != null) thumbs.put(key, bitmap);
        }
        view.setImageBitmap(bitmap);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("main", mainImage);
        state.putStringArrayList("extra", extraImages);
    }
}
