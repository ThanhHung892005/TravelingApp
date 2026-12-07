package com.example.travelingapp.activity;

import com.example.travelingapp.R;

import android.Manifest;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.BookingAlerts;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

public class SettingsActivity extends AppCompatActivity {
    private static final String ASKED_ALERTS = "asked_alert_permission";
    private static final String EMAIL_OFFERS = "email_offers";
    private SharedPreferences preferences;
    private MaterialSwitch alerts;
    private MaterialSwitch email;
    private MaterialButton openAndroid;
    private TextView feedback;
    private int userId;
    private boolean updating;
    private boolean permissionPending;
    private boolean enableOnReturn;

    private final ActivityResultLauncher<String> notificationPermission = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), granted -> {
                permissionPending = false;
                if (!activeSession()) return;
                if (granted && BookingAlerts.canPost(this)) {
                    persist(BookingAlerts.ENABLED, true);
                } else {
                    updateControls();
                    say("Thông báo Android đang tắt. Bạn vẫn xem được cập nhật trong app.");
                }
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getUser(userId);
            }
        }, user -> {
            if (user == null || user.locked) finish();
        });
        preferences = BookingAlerts.preferences(this, userId);
        if (state != null) {
            permissionPending = state.getBoolean("permissionPending");
            enableOnReturn = state.getBoolean("enableOnReturn");
        }
        SpecScreen screen = new SpecScreen(this, "Cài đặt", this::finish);
        screen.scroll.setId(R.id.settings_scroll);
        screen.heading("Tuỳ chọn");
        screen.card("Ngôn ngữ", "Mặc định của app");
        screen.card("Tiền tệ hiển thị", "USD");
        LinearLayout notifications = screen.card("Notifications", "Cập nhật đặt chỗ vẫn xem được trong app.");
        alerts = new MaterialSwitch(this);
        alerts.setShowText(false);
        alerts.setText("Báo đặt chỗ trên máy này");
        alerts.setMinHeight(screen.dp(48));
        alerts.setOnCheckedChangeListener((control, enabled) -> changeAlerts(enabled));
        notifications.addView(alerts);
        openAndroid = screen.button("Mở cài đặt thông báo Android", this::openSystemSettings, false);
        notifications.addView(openAndroid);
        email = new MaterialSwitch(this);
        email.setShowText(false);
        email.setText("Ưu đãi qua email");
        email.setMinHeight(screen.dp(48));
        email.setOnCheckedChangeListener((control, enabled) -> {
            if (!updating && activeSession()) persist(EMAIL_OFFERS, enabled);
        });
        notifications.addView(email);
        notifications.addView(screen.text("Lựa chọn email được lưu trên máy này.", 14, SpecScreen.MUTED, false));

        feedback = screen.text("", 14, SpecScreen.TEAL, false);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(View.GONE);
        screen.body.addView(feedback);

        LinearLayout about = screen.card("Giới thiệu", appVersion());
        about.addView(screen.button("Quyền riêng tư", () -> showInfo("Quyền riêng tư",
                "Hồ sơ, tuỳ chọn và đặt chỗ được lưu trên máy này. "
                        + "Ảnh đại diện đã chọn được sao chép vào bộ nhớ riêng của app."), false));
        about.addView(screen.button("Điều khoản", () -> showInfo("Điều khoản demo",
                "Đặt chỗ và thanh toán demo không giữ chỗ thật và không trừ tiền."), false));
        about.addView(screen.button("Xem giới thiệu", () ->
                startActivity(new Intent(this, OnboardingActivity.class).putExtra(OnboardingActivity.REPLAY, true)), false));
        setContentView(screen.root);
        updateControls();
    }

    @Override protected void onResume() {
        super.onResume();
        if (preferences == null || !activeSession()) {
            finish();
            return;
        }
        if (enableOnReturn && BookingAlerts.canPost(this)) {
            enableOnReturn = false;
            persist(BookingAlerts.ENABLED, true);
        } else {
            enableOnReturn = false;
            updateControls();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("permissionPending", permissionPending);
        state.putBoolean("enableOnReturn", enableOnReturn);
        super.onSaveInstanceState(state);
    }

    private boolean activeSession() {
        return userId > 0 && !isFinishing() && new SessionManager(this).getUserId() == userId;
    }

    private void changeAlerts(boolean enabled) {
        if (updating || !activeSession()) return;
        if (!enabled || BookingAlerts.canPost(this)) {
            persist(BookingAlerts.ENABLED, enabled);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && (!preferences.getBoolean(ASKED_ALERTS, false)
                || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            permissionPending = true;
            preferences.edit().putBoolean(ASKED_ALERTS, true).apply();
            updateControls();
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        } else {
            updateControls();
            say("Hãy cho phép thông báo trong cài đặt Android để bật báo đặt chỗ.");
        }
    }

    private void persist(String key, boolean enabled) {
        boolean before = preferences.getBoolean(key, false);
        if (preferences.edit().putBoolean(key, enabled).commit()) {
            if (BookingAlerts.ENABLED.equals(key) && !enabled) BookingAlerts.clear(this);
            say("Đã lưu tuỳ chọn.");
        } else {
            preferences.edit().putBoolean(key, before).apply();
            say("Không lưu được tuỳ chọn. Đã khôi phục cài đặt trước.");
        }
        updateControls();
    }

    private void updateControls() {
        boolean allowed = BookingAlerts.canPost(this);
        updating = true;
        alerts.setChecked(preferences.getBoolean(BookingAlerts.ENABLED, false) && allowed);
        alerts.setEnabled(!permissionPending);
        email.setChecked(preferences.getBoolean(EMAIL_OFFERS, false));
        openAndroid.setVisibility(allowed || permissionPending ? View.GONE : View.VISIBLE);
        updating = false;
    }

    private void openSystemSettings() {
        enableOnReturn = true;
        startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
    }

    private void say(String text) {
        feedback.setText(text);
        feedback.setVisibility(View.VISIBLE);
    }

    private void showInfo(String title, String text) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("Xong", null).show();
    }

    private String appVersion() {
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            if (version != null) return "Traveling " + version;
        } catch (PackageManager.NameNotFoundException ignored) {
            // The package is normally available while the app is running.
        }
        return "Traveling";
    }
}
