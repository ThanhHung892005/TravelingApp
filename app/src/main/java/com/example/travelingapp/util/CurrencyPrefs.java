package com.example.travelingapp.util;

import android.content.Context;

// Lưu tiền tệ hiển thị đã chọn (theo máy).
public final class CurrencyPrefs {
    private static final String FILE = "display_prefs";
    private static final String KEY = "currency";

    private CurrencyPrefs() {}

    public static void load(Context context) {
        PricingUtil.setCurrency(context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                .getString(KEY, PricingUtil.USD));
    }

    public static void save(Context context, String code) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, code).apply();
        PricingUtil.setCurrency(code);
    }
}
