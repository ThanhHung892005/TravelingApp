package com.example.travelingapp.util;

import android.content.Context;
import android.content.SharedPreferences;

// Lưu phiên đăng nhập bằng SharedPreferences (xem Chương 5 + LoginSharePreference.pdf)
public class SessionManager {

    private static final String PREF_NAME = "traveling_session";
    private final SharedPreferences pref;

    public SessionManager(Context context) {
        pref = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public void saveLogin(int userId, String name) {
        pref.edit().putInt("user_id", userId).putString("user_name", name).apply();
    }

    public boolean isLoggedIn() {
        return pref.getInt("user_id", -1) != -1;
    }

    public int getUserId() {
        return pref.getInt("user_id", -1);
    }

    public String getUserName() {
        return pref.getString("user_name", "");
    }

    public void logout() {
        pref.edit().clear().apply();
    }
}
