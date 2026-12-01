package com.example.travelingapp.util;

import com.example.travelingapp.activity.AdminRequestsActivity;
import com.example.travelingapp.activity.MainActivity;

// Chọn màn hình chính theo vai trò: Admin có màn riêng, Khách và Chủ nhà dùng MainActivity.
public class RoleUtil {
    public static Class<?> homeActivity(String role) {
        return Constants.ROLE_ADMIN.equals(role) ? AdminRequestsActivity.class : MainActivity.class;
    }
}
