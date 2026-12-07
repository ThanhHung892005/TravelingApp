package com.example.travelingapp.activity;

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

import com.example.travelingapp.db.DatabaseHelper;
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
    private ImageView avatar;
    private MaterialButton save;
    private MaterialButton remove;
    private android.widget.TextView photoStatus;
    private android.widget.TextView saveStatus;
    private User user;
    private DatabaseHelper.ProfileDetails details;
    private Uri photo;
    private Bitmap photoPreview;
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
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            int id = new SessionManager(this).getUserId();
            user = db.getUser(id);
            details = db.getProfileDetails(id);
        }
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
        if (!currentUser()) finish();
    }

    private boolean currentUser() {
        return user != null && !user.locked && new SessionManager(this).getUserId() == user.id;
    }

    private void editProfile() {
        SpecScreen screen = new SpecScreen(this, completing ? "Complete profile" : "Edit profile", this::leaveEditor);
        screen.heading(completing ? "Make it yours" : "Edit your profile");
        if (completing) screen.paragraph("Add your name to continue. Email and photo are optional.");
        screen.scroll.setId(1603);
        avatar = new ImageView(this);
        avatar.setContentDescription("Profile photo");
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(screen.shape(SpecScreen.PALE, 0, 40));
        avatar.setClipToOutline(true);
        android.widget.LinearLayout.LayoutParams size = new android.widget.LinearLayout.LayoutParams(screen.dp(80), screen.dp(80));
        size.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        screen.body.addView(avatar, size);
        screen.body.addView(screen.button("Change photo", () -> picker.launch(new String[]{"image/jpeg", "image/png"}), false));
        remove = screen.button("Remove photo", () -> {
            photoRequest++;
            loadingPhoto = false;
            releasePhoto();
            removePhoto = details.avatar != null;
            clearPhotoStatus();
            renderPhoto();
            updateSave();
        }, false);
        screen.body.addView(remove);
        photoStatus = screen.text("", 14, SpecScreen.MUTED, false);
        photoStatus.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        photoStatus.setVisibility(android.view.View.GONE);
        screen.body.addView(photoStatus);
        name = field(screen, 1601, "Full name", user.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 160);
        email = field(screen, 1602, "Email (optional)", details.email,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);
        screen.card("Mobile number", details.mobile == null ? "No verified number" : details.mobile + " · Demo verified");
        saveStatus = screen.text("", 14, SpecScreen.INK, false);
        saveStatus.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        screen.body.addView(saveStatus);
        save = screen.action(completing ? "Continue" : "Save changes", this::saveProfile, true);
        PhoneAuthActivity.watch(name, this::updateSave);
        PhoneAuthActivity.watch(email, this::updateSave);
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
        email.setError(validEmail ? null : "Enter a valid email address.");
        boolean validName = ProfileFields.validName(fullName);
        name.setError(!fullName.isEmpty() && !validName ? "Enter a name from 2 to 80 characters." : null);
        save.setEnabled(!loadingPhoto && validName && validEmail && dirty());
        remove.setEnabled(loadingPhoto || photo != null || (details.avatar != null && !removePhoto));
    }

    private boolean dirty() {
        return !ProfileFields.normalize(name.getText().toString()).equals(ProfileFields.normalize(user.name))
                || !ProfileFields.normalize(email.getText().toString()).equals(ProfileFields.normalize(details.email))
                || photo != null || removePhoto;
    }

    private void saveProfile() {
        if (!save.isEnabled() || !currentUser()) return;
        save.setEnabled(false);
        saveStatus.setText("Saving profile…");
        String fullName = ProfileFields.normalize(name.getText().toString());
        String contactEmail = ProfileFields.normalize(email.getText().toString());
        String nameChange = fullName.equals(ProfileFields.normalize(user.name)) ? null : fullName;
        String emailChange = contactEmail.equals(ProfileFields.normalize(details.email)) ? null : contactEmail;
        boolean avatarChanged = removePhoto || photo != null;
        String filename = removePhoto ? null : details.avatar;
        File replacement = null;
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            if (photo != null) {
                replacement = new File(getFilesDir(), "avatar_" + UUID.randomUUID() + ".jpg");
                try (FileOutputStream output = new FileOutputStream(replacement)) {
                    if (photoPreview == null || !photoPreview.compress(Bitmap.CompressFormat.JPEG, 88, output)) {
                        throw new IOException("Could not encode photo");
                    }
                }
                filename = replacement.getName();
            }
            if (!db.saveProfileChanges(user.id, nameChange, emailChange, avatarChanged, details.avatar, filename)) {
                throw new IOException("Could not update profile");
            }
        } catch (IOException | RuntimeException error) {
            if (replacement != null) replacement.delete();
            saveStatus.setText("Could not save your profile. Your changes are still here. Try again.");
            updateSave();
            return;
        }
        if (details.avatar != null && !details.avatar.equals(filename)) new File(getFilesDir(), details.avatar).delete();
        releasePhoto();
        if (nameChange != null) {
            user.name = nameChange;
            new SessionManager(this).saveLogin(user.id, nameChange);
        }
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
        Bitmap image = removePhoto || details.avatar == null ? null
                : BitmapFactory.decodeFile(new File(getFilesDir(), details.avatar).getAbsolutePath());
        if (image != null) {
            avatar.setImageBitmap(image);
            avatar.setContentDescription("Profile photo");
        }
        else {
            avatar.setImageResource(android.R.drawable.ic_menu_myplaces);
            avatar.setContentDescription("Default profile photo");
        }
    }

    private void loadPreview(Uri uri, boolean newSelection) {
        int request = ++photoRequest;
        loadingPhoto = true;
        showPhotoStatus("Loading photo…");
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
                    if (result == null) throw new IOException("Photo unavailable");
                    if (newSelection && !uri.equals(photo)) {
                        getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        releasePhoto();
                        photo = uri;
                    }
                    photoPreview = result;
                    removePhoto = false;
                    avatar.setImageBitmap(result);
                    avatar.setContentDescription("Selected profile photo");
                    clearPhotoStatus();
                } catch (IOException | SecurityException failure) {
                    if (!newSelection) {
                        releasePhoto();
                        renderPhoto();
                    }
                    showPhotoStatus("Could not open this photo. Choose a JPEG or PNG up to 5 MB.");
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
            if (source == null) throw new IOException("Missing photo");
            byte[] buffer = new byte[8192];
            int count;
            while ((count = source.read(buffer)) != -1) {
                if (bytes.size() + count > 5 * 1024 * 1024) throw new IOException("Photo too large");
                bytes.write(buffer, 0, count);
            }
            data = bytes.toByteArray();
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (!"image/jpeg".equals(options.outMimeType) && !"image/png".equals(options.outMimeType)) {
            throw new IOException("Unsupported photo");
        }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 720) options.inSampleSize *= 2;
        options.inJustDecodeBounds = false;
        Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
        if (bitmap == null) throw new IOException("Invalid photo");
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
                .setTitle(completing ? "Leave profile setup?" : "Discard changes?")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton(completing ? "Log out" : "Discard", (dialog, button) -> {
                    releasePhoto();
                    if (completing) {
                        new SessionManager(this).logout();
                        startActivity(new Intent(this, PhoneAuthActivity.class)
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
