package com.example.travelingapp.activity;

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

import com.example.travelingapp.db.DatabaseHelper;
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
                    say("Android notifications are off. You can still read updates in the app.");
                }
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            User user = db.getUser(userId);
            if (user == null || user.locked) {
                finish();
                return;
            }
        }
        preferences = BookingAlerts.preferences(this, userId);
        if (state != null) {
            permissionPending = state.getBoolean("permissionPending");
            enableOnReturn = state.getBoolean("enableOnReturn");
        }
        SpecScreen screen = new SpecScreen(this, "Settings", this::finish);
        screen.scroll.setId(1701);
        screen.heading("Preferences");
        screen.card("Language", "App default");
        screen.card("Display currency", "USD");
        LinearLayout notifications = screen.card("Notifications", "Booking updates stay available in the app.");
        alerts = new MaterialSwitch(this);
        alerts.setShowText(false);
        alerts.setText("Booking alerts on this device");
        alerts.setMinHeight(screen.dp(48));
        alerts.setOnCheckedChangeListener((control, enabled) -> changeAlerts(enabled));
        notifications.addView(alerts);
        openAndroid = screen.button("Open Android notification settings", this::openSystemSettings, false);
        notifications.addView(openAndroid);
        email = new MaterialSwitch(this);
        email.setShowText(false);
        email.setText("Email offers");
        email.setMinHeight(screen.dp(48));
        email.setOnCheckedChangeListener((control, enabled) -> {
            if (!updating && activeSession()) persist(EMAIL_OFFERS, enabled);
        });
        notifications.addView(email);
        notifications.addView(screen.text("Email preference is stored on this device.", 14, SpecScreen.MUTED, false));

        feedback = screen.text("", 14, SpecScreen.TEAL, false);
        feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(View.GONE);
        screen.body.addView(feedback);

        LinearLayout about = screen.card("About", appVersion());
        about.addView(screen.button("Privacy", () -> showInfo("Privacy",
                "Profile details, preferences and bookings are stored on this device. "
                        + "A selected profile photo is copied to private app storage."), false));
        about.addView(screen.button("Terms", () -> showInfo("Demo terms",
                "Demo bookings and payments do not reserve actual accommodation or charge money."), false));
        about.addView(screen.button("View introduction", () ->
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
            say("Allow notifications in Android settings to enable booking alerts.");
        }
    }

    private void persist(String key, boolean enabled) {
        boolean before = preferences.getBoolean(key, false);
        if (preferences.edit().putBoolean(key, enabled).commit()) {
            if (BookingAlerts.ENABLED.equals(key) && !enabled) BookingAlerts.clear(this);
            say("Preference saved.");
        } else {
            preferences.edit().putBoolean(key, before).apply();
            say("Could not save this preference. Your previous setting was restored.");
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
        new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("Done", null).show();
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
