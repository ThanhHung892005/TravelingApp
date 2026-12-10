package com.example.travelingapp.util;

import android.content.Context;
import android.content.Intent;

import com.example.travelingapp.activity.AccountActivity;
import com.example.travelingapp.activity.AdminRequestsActivity;
import com.example.travelingapp.activity.MainActivity;
import com.example.travelingapp.model.User;

// Chọn màn hình chính theo vai trò: Admin có màn riêng, Khách và Chủ nhà dùng MainActivity.
public class RoleUtil {
    public static Class<?> homeActivity(String role) {
        return Constants.ROLE_ADMIN.equals(role) ? AdminRequestsActivity.class : MainActivity.class;
    }

    public static boolean needsProfile(User user) {
        return !Constants.ROLE_ADMIN.equals(user.role)
                && (user.needsProfile || ProfileFields.normalize(user.name).isEmpty());
    }

    public static Intent sessionHome(Context context, User user, int tab) {
        Class<?> destination = needsProfile(user) ? AccountActivity.class : homeActivity(user.role);
        return new Intent(context, destination).putExtra(Constants.EXTRA_OPEN_TAB, Math.max(0, Math.min(4, tab)));
    }
}
