package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.view.SpecScreen;

public class OnboardingActivity extends AppCompatActivity {
    public static final String REPLAY = "replay";
    private static final String PREFS = "onboarding";
    private static final String COMPLETED = "completed";
    private static final String[] TITLES = {"Explore unique stays", "Find the right dates", "Book with confidence"};
    private static final String[] DETAILS = {
            "Discover beautiful places for your next getaway.",
            "Choose travel dates and find a stay with room for everyone.",
            "Review the price and cancellation policy before you confirm."
    };
    private static final int[] IMAGES = {R.drawable.onboarding_cover, R.drawable.room2, R.drawable.room3};
    private int page;

    public static boolean completed(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(COMPLETED, false);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = state == null ? 0 : state.getInt("page");
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (page > 0) {
                    page--;
                    render();
                } else if (getIntent().getBooleanExtra(REPLAY, false)) {
                    finish();
                } else {
                    new AlertDialog.Builder(OnboardingActivity.this)
                            .setTitle("Skip the introduction?")
                            .setNegativeButton("Keep exploring", null)
                            .setPositiveButton("Skip", (dialog, which) -> complete())
                            .show();
                }
            }
        });
        render();
    }

    private void render() {
        SpecScreen screen = new SpecScreen(this, "", null);
        LinearLayout.LayoutParams skip = new LinearLayout.LayoutParams(-2, -2);
        skip.gravity = Gravity.END;
        screen.body.addView(screen.button("Skip", this::complete, false), skip);
        ImageView photo = new ImageView(this);
        photo.setImageResource(IMAGES[page]);
        photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        photo.setBackground(screen.shape(SpecScreen.PALE, 0, 12));
        photo.setClipToOutline(true);
        photo.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        screen.body.addView(photo, -1, screen.dp(286));
        TextView indicator = screen.text((page + 1) + " of " + TITLES.length, 14, SpecScreen.TEAL, true);
        indicator.setGravity(Gravity.CENTER);
        indicator.setPadding(0, screen.dp(16), 0, screen.dp(16));
        screen.body.addView(indicator);
        screen.heading(TITLES[page]);
        screen.paragraph(DETAILS[page]);
        screen.action(page == TITLES.length - 1 ? "Get started" : "Next", () -> {
            if (page == TITLES.length - 1) complete();
            else {
                page++;
                render();
            }
        }, true);
        setContentView(screen.root);
    }

    private void complete() {
        if (!getIntent().getBooleanExtra(REPLAY, false)) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(COMPLETED, true).apply();
            startActivity(new Intent(this, PhoneAuthActivity.class).putExtra(PhoneAuthActivity.REGISTER, true));
        }
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("page", page);
        super.onSaveInstanceState(state);
    }
}
