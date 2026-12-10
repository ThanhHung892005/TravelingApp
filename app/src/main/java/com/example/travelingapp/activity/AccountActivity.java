package com.example.travelingapp.activity;

import com.example.travelingapp.util.AuthUtil;
import com.example.travelingapp.util.TextWatch;
import com.example.travelingapp.R;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Patterns;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.ProfileDetails;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.ProfileFields;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

public class AccountActivity extends AppCompatActivity {
    public static final String PAGE = "page";
    public static final String EDIT = "edit";
    private EditText name;
    private EditText email;
    private EditText phone;
    private ImageView avatar;
    private MaterialButton save;
    private MaterialButton remove;
    private android.widget.TextView photoStatus;
    private android.widget.TextView saveStatus;
    private User user;
    private ProfileDetails details;
    private Uri photo;
    private Bitmap photoPreview;
    private Bitmap serverAvatar;    // ảnh đại diện hiện có trên server
    private boolean loadingPhoto;
    private int photoRequest;
    private final java.util.concurrent.ExecutorService photoReader = java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean removePhoto;
    private boolean completing;

    private final ActivityResultLauncher<String[]> picker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) loadPreview(uri, true);
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        android.widget.ProgressBar loading = new android.widget.ProgressBar(this);
        setContentView(loading);
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                int id = new SessionManager(this).getUserId();
                User me = db.getUser(id);
                ProfileDetails info = db.getProfileDetails(id);
                Bitmap picture = null;
                if (info.hasAvatar) {      // tải ảnh đại diện (base64) từ server
                    byte[] raw = android.util.Base64.decode(db.getAvatarBase64(), android.util.Base64.DEFAULT);
                    picture = BitmapFactory.decodeByteArray(raw, 0, raw.length);
                }
                return new Object[]{me, info, picture};
            }
        }, loaded -> {
            user = (User) loaded[0];
            details = (ProfileDetails) loaded[1];
            serverAvatar = (Bitmap) loaded[2];
            begin(state);
        });
    }

    // Chạy sau khi đã tải xong hồ sơ từ server
    private void begin(Bundle state) {
        if (user == null || user.locked) {
            finish();
            return;
        }
        String page = getIntent().getStringExtra(PAGE);
        completing = RoleUtil.needsProfile(user);
        if (completing || EDIT.equals(page)) {
            if (state != null) {
                photo = state.getParcelable("photo");
                removePhoto = state.getBoolean("removePhoto");
            }
            editProfile();
            getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
                @Override public void handleOnBackPressed() { leaveEditor(); }
            });
        } else {
            startActivity(new Intent(this, SettingsActivity.class));
            finish();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (user != null && !currentUser()) finish();   // user còn null = đang tải hồ sơ từ server
    }

    private boolean currentUser() {
        return user != null && !user.locked && new SessionManager(this).getUserId() == user.id;
    }

    private void editProfile() {
        SpecScreen screen = new SpecScreen(this, completing ? "Hoàn tất hồ sơ" : "Sửa hồ sơ", this::leaveEditor);
        screen.heading(completing ? "Hoàn tất hồ sơ của bạn" : "Sửa hồ sơ của bạn");
        if (completing) screen.paragraph("Điền họ tên, Gmail và số điện thoại để bắt đầu sử dụng. Ảnh là tuỳ chọn.");
        screen.scroll.setId(R.id.account_scroll);
        avatar = new ImageView(this);
        avatar.setContentDescription("Ảnh đại diện");
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(screen.shape(SpecScreen.PALE, 0, 40));
        avatar.setClipToOutline(true);
        android.widget.LinearLayout.LayoutParams size = new android.widget.LinearLayout.LayoutParams(screen.dp(80), screen.dp(80));
        size.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        screen.body.addView(avatar, size);
        screen.body.addView(screen.button("Đổi ảnh", () -> picker.launch(new String[]{"image/jpeg", "image/png"}), false));
        remove = screen.button("Xoá ảnh", () -> {
            photoRequest++;
            loadingPhoto = false;
            releasePhoto();
            removePhoto = details.hasAvatar;
            clearPhotoStatus();
            renderPhoto();
            updateSave();
        }, false);
        screen.body.addView(remove);
        photoStatus = screen.text("", 14, SpecScreen.MUTED, false);
        photoStatus.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        photoStatus.setVisibility(android.view.View.GONE);
        screen.body.addView(photoStatus);
        name = field(screen, 1601, "Họ và tên", user.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 160);
        // Mới đăng ký: điền sẵn Gmail của tài khoản
        email = field(screen, 1602, completing ? "Gmail" : "Email (tuỳ chọn)",
                completing && details.email == null ? user.email : details.email,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);
        phone = field(screen, 1603, completing ? "Số điện thoại" : "Số điện thoại (tuỳ chọn)", details.phone, InputType.TYPE_CLASS_PHONE, 10);
        saveStatus = screen.text("", 14, SpecScreen.INK, false);
        saveStatus.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        screen.body.addView(saveStatus);
        save = screen.action(completing ? "Tiếp tục" : "Lưu thay đổi", this::saveProfile, true);
        TextWatch.on(name, this::updateSave);
        TextWatch.on(email, this::updateSave);
        TextWatch.on(phone, this::updateSave);
        renderPhoto();
        updateSave();
        setContentView(screen.root);
    }

    private EditText field(SpecScreen screen, int id, String label, String initial, int type, int max) {
        android.widget.TextView fieldLabel = screen.text(label, 14, SpecScreen.INK, true);
        fieldLabel.setLabelFor(id);
        screen.body.addView(fieldLabel);
        EditText input = new EditText(this);
        input.setId(id);
        input.setHint(label);
        input.setInputType(type);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        input.setText(initial);
        input.setMinHeight(screen.dp(52));
        screen.body.addView(input, -1, -2);
        return input;
    }

    private void updateSave() {
        String fullName = ProfileFields.normalize(name.getText().toString());
        String address = ProfileFields.normalize(email.getText().toString());
        boolean validEmail = address.isEmpty() || Patterns.EMAIL_ADDRESS.matcher(address).matches();
        email.setError(validEmail ? null : "Nhập địa chỉ email hợp lệ.");
        boolean validName = ProfileFields.validName(fullName);
        name.setError(!fullName.isEmpty() && !validName ? "Nhập tên từ 2 đến 80 ký tự." : null);
        boolean validPhone = ProfileFields.validPhone(phone.getText().toString());
        phone.setError(validPhone ? null : "Số điện thoại gồm 10 chữ số, bắt đầu bằng 0.");
        // Hoàn tất hồ sơ: cả ba ô đều bắt buộc
        boolean filled = !completing || (AuthUtil.isValidEmail(AuthUtil.normalizeEmail(address))
                && !ProfileFields.normalize(phone.getText().toString()).isEmpty());
        save.setEnabled(!loadingPhoto && validName && validEmail && validPhone && filled && dirty());
        remove.setEnabled(loadingPhoto || photo != null || (details.hasAvatar && !removePhoto));
    }

    private boolean dirty() {
        return !ProfileFields.normalize(name.getText().toString()).equals(ProfileFields.normalize(user.name))
                || !ProfileFields.normalize(email.getText().toString()).equals(ProfileFields.normalize(details.email))
                || !ProfileFields.normalize(phone.getText().toString()).equals(ProfileFields.normalize(details.phone))
                || photo != null || removePhoto;
    }

    private void saveProfile() {
        if (!save.isEnabled() || !currentUser()) return;
        save.setEnabled(false);
        saveStatus.setText("Đang lưu hồ sơ…");
        String fullName = ProfileFields.normalize(name.getText().toString());
        String contactEmail = ProfileFields.normalize(email.getText().toString());
        String nameChange = fullName.equals(ProfileFields.normalize(user.name)) ? null : fullName;
        String emailChange = contactEmail.equals(ProfileFields.normalize(details.email)) ? null : contactEmail;
        String phoneValue = ProfileFields.normalize(phone.getText().toString());
        String phoneChange = phoneValue.equals(ProfileFields.normalize(details.phone)) ? null : phoneValue;
        boolean removeAvatar = removePhoto;
        Bitmap newPhoto = photo != null ? photoPreview : null;
        boolean photoChosen = photo != null;
        Net.run(this, () -> {
            String avatarBase64 = null;                  // null = giữ nguyên ảnh cũ
            if (removeAvatar) avatarBase64 = "";
            if (photoChosen) {
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                if (newPhoto == null || !newPhoto.compress(Bitmap.CompressFormat.JPEG, 85, jpeg)) {
                    throw new ApiException(0, "Không xử lý được ảnh");
                }
                avatarBase64 = android.util.Base64.encodeToString(jpeg.toByteArray(), android.util.Base64.NO_WRAP);
            }
            try (ApiClient db = new ApiClient(this)) {
                return db.saveProfile(nameChange, emailChange, phoneChange, avatarBase64);
            }
        }, saved -> {
            releasePhoto();
            user.name = saved.name;
            user.needsProfile = saved.needsProfile;
            new SessionManager(this).saveLogin(user.id, saved.name);
            finishSave();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            saveStatus.setText("Không lưu được hồ sơ. Thay đổi vẫn còn, hãy thử lại.");
            updateSave();
        });
    }

    private void finishSave() {
        if (completing) {
            Intent home = RoleUtil.sessionHome(this, user, getIntent().getIntExtra(Constants.EXTRA_OPEN_TAB, 0));
            startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        }
        finish();
    }

    private void renderPhoto() {
        if (photo != null) {
            if (photoPreview == null) loadPreview(photo, false);
            else avatar.setImageBitmap(photoPreview);
            return;
        }
        Bitmap image = removePhoto ? null : serverAvatar;
        if (image != null) {
            avatar.setImageBitmap(image);
            avatar.setContentDescription("Ảnh đại diện");
        }
        else {
            avatar.setImageResource(android.R.drawable.ic_menu_myplaces);
            avatar.setContentDescription("Ảnh đại diện mặc định");
        }
    }

    private void loadPreview(Uri uri, boolean newSelection) {
        int request = ++photoRequest;
        loadingPhoto = true;
        showPhotoStatus("Đang tải ảnh…");
        if (save != null) updateSave();
        photoReader.execute(() -> {
            Bitmap preview;
            try {
                preview = readPhoto(uri);
            } catch (IOException | SecurityException failure) {
                preview = null;
            }
            Bitmap result = preview;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed() || request != photoRequest) return;
                loadingPhoto = false;
                try {
                    if (result == null) throw new IOException("Không có ảnh");
                    if (newSelection && !uri.equals(photo)) {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        releasePhoto();
                        photo = uri;
                    }
                    photoPreview = result;
                    removePhoto = false;
                    avatar.setImageBitmap(result);
                    avatar.setContentDescription("Ảnh đại diện đã chọn");
                    clearPhotoStatus();
                } catch (IOException | SecurityException failure) {
                    if (!newSelection) {
                        releasePhoto();
                        renderPhoto();
                    }
                    showPhotoStatus("Không mở được ảnh. Chọn ảnh JPEG hoặc PNG tối đa 5 MB.");
                }
                updateSave();
            });
        });
    }

    private void showPhotoStatus(String message) {
        photoStatus.setText(message);
        photoStatus.setVisibility(android.view.View.VISIBLE);
    }

    private void clearPhotoStatus() {
        photoStatus.setVisibility(android.view.View.GONE);
    }

    private Bitmap readPhoto(Uri uri) throws IOException {
        byte[] data;
        try (InputStream source = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            if (source == null) throw new IOException("Thiếu ảnh");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = source.read(buffer)) != -1) {
                if (bytes.size() + count > 5 * 1024 * 1024) throw new IOException("Ảnh quá lớn");
                bytes.write(buffer, 0, count);
            }
            data = bytes.toByteArray();
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (!"image/jpeg".equals(options.outMimeType) && !"image/png".equals(options.outMimeType)) {
            throw new IOException("Ảnh không được hỗ trợ");
        }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 720) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) throw new IOException("Ảnh không hợp lệ");
        return bitmap;
    }

    private void releasePhoto() {
        if (photo == null) return;
        try {
            getContentResolver().releasePersistableUriPermission(photo, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // The provider may have already revoked this grant.
        }
        photo = null;
        photoPreview = null;
    }

    private void leaveEditor() {
        if (!completing && !dirty()) {
            finish();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(completing ? "Thoát thiết lập hồ sơ?" : "Bỏ thay đổi?")
                .setNegativeButton("Tiếp tục sửa", null)
                .setPositiveButton(completing ? "Đăng xuất" : "Bỏ", (dialog, button) -> {
                    releasePhoto();
                    if (completing) {
                        new SessionManager(this).logout();
                        startActivity(new Intent(this, LoginActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK));
                    }
                    finish();
                }).show();
    }

    @Override protected void onDestroy() {
        photoReader.shutdownNow();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putParcelable("photo", photo);
        state.putBoolean("removePhoto", removePhoto);
        super.onSaveInstanceState(state);
    }
}
