package com.example.travelingapp.view;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.example.travelingapp.R;
import com.google.android.material.button.MaterialButton;

public final class SpecScreen {
    public static final int INK = 0xff20252b;
    public static final int MUTED = 0xff586578;
    public static final int TEAL = 0xff007580;
    public static final int PALE = 0xffeaf8fa;

    public final LinearLayout root;
    public final LinearLayout body;
    public final LinearLayout footer;
    public final ScrollView scroll;
    private final Context context;

    public SpecScreen(Context context, String title, Runnable back) {
        this(context, title, back, new ScrollView(context));
    }

    public SpecScreen(Context context, String title, Runnable back, ScrollView scroll) {
        this.context = context;
        root = column();
        root.setBackgroundColor(0xffffffff);
        if (back != null) {
            FrameLayout header = new FrameLayout(context);
            TextView label = text(title, 16, INK, true);
            label.setGravity(Gravity.CENTER);
            label.setPadding(dp(56), dp(8), dp(56), dp(8));
            label.setMinHeight(dp(52));
            header.addView(label, -1, -2);
            android.widget.ImageButton up = new android.widget.ImageButton(context);
            up.setImageResource(R.drawable.ic_back);
            up.setBackgroundResource(R.drawable.bg_back);
            up.setElevation(dp(3));
            up.setContentDescription(context.getString(R.string.cd_back));
            up.setOnClickListener(view -> back.run());
            FrameLayout.LayoutParams upParams = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER_VERTICAL);
            upParams.setMarginStart(dp(12));
            header.addView(up, upParams);
            header.setPadding(0, dp(4), 0, dp(4));
            root.addView(header, -1, -2);
        }
        this.scroll = scroll;
        scroll.setFillViewport(true);
        body = column();
        body.setPadding(dp(20), dp(16), dp(20), dp(12));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        footer = column();
        footer.setPadding(dp(20), 0, dp(20), dp(12));
    }

    public void showFooter() {
        if (footer.getParent() == null) root.addView(footer);
    }

    public int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    public LinearLayout column() {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    public TextView text(String value, int size, int color, boolean bold) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return label;
    }

    public void heading(String value) {
        TextView title = text(value, 26, INK, true);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        body.addView(title);
    }

    public void paragraph(String value) {
        TextView label = text(value, 15, MUTED, false);
        label.setPadding(0, dp(6), 0, dp(12));
        body.addView(label);
    }

    public LinearLayout card(String title, String detail) {
        return card(body, title, detail);
    }

    public LinearLayout card(LinearLayout container, String title, String detail) {
        LinearLayout card = column();
        card.setBackground(shape(0xffffffff, 0xffdce4e7, 12));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.addView(text(title, 16, INK, true));
        if (detail != null) {
            TextView description = text(detail, 14, MUTED, false);
            description.setPadding(0, dp(6), 0, 0);
            card.addView(description);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(8), 0, dp(4));
        container.addView(card, params);
        return card;
    }

    public MaterialButton button(String label, Runnable action, boolean filled) {
        MaterialButton button = new MaterialButton(context);
        button.setAllCaps(false);
        button.setLetterSpacing(0);
        button.setMinHeight(dp(48));
        button.setStateListAnimator(null);
        button.setText(label);
        button.setCornerRadius(dp(14));
        button.setBackgroundTintList(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{0xffe0e5e7, filled ? TEAL : PALE}));
        button.setTextColor(new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{MUTED, filled ? 0xffffffff : TEAL}));
        if (action != null) button.setOnClickListener(view -> action.run());
        return button;
    }

    public MaterialButton action(String label, Runnable action, boolean filled) {
        showFooter();
        MaterialButton button = button(label, action, filled);
        footer.addView(button, -1, -2);
        return button;
    }

    public GradientDrawable shape(int background, int stroke, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(background);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }
}
