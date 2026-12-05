package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.SessionManager;

// Màn hình chào: hiện logo 2 giây rồi chuyển màn hình tuỳ theo đã đăng nhập hay chưa.
public class SplashActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        Anim.pop(findViewById(R.id.imgLogo));
        Anim.riseIn(findViewById(R.id.tvBrand), 4);

        final SessionManager session = new SessionManager(this);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Class<?> target = LoginActivity.class;
            if (session.isLoggedIn()) {
                // Đọc vai trò từ DB: Admin vào màn riêng; tài khoản bị khoá hoặc đã xoá thì đăng xuất
                User u = new DatabaseHelper(this).getUser(session.getUserId());
                if (u == null || u.locked) {
                    session.logout();
                } else {
                    target = RoleUtil.homeActivity(u.role);
                }
            }
            startActivity(new Intent(SplashActivity.this, target));
            finish(); // đóng Splash để nhấn Back không quay lại
        }, 2000);
    }
}
