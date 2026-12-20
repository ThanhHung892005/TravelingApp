package com.example.travelingapp.util;

import android.content.Context;
import android.content.Intent;

import com.example.travelingapp.activity.AccountActivity;
import com.example.travelingapp.activity.MainActivity;
import com.example.travelingapp.model.User;

// Ứng dụng chỉ có vai trò Khách: mọi tài khoản vào MainActivity.
public class RoleUtil {
    public static Class<?> homeActivity(String role) {
        return MainActivity.class;
    }

    // Không còn bắt "Hoàn tất hồ sơ": đăng ký / đăng nhập xong vào thẳng trang chủ (SĐT, ảnh sửa sau ở Hồ sơ)
    public static boolean needsProfile(User user) {
        return false;
    }

    public static Intent sessionHome(Context context, User user, int tab) {
        Class<?> destination = needsProfile(user) ? AccountActivity.class : homeActivity(user.role);
        return new Intent(context, destination).putExtra(Constants.EXTRA_OPEN_TAB, Math.max(0, Math.min(4, tab)));
    }
}
