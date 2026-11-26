package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.util.SessionManager;

// Màn hình chào: hiện logo 2 giây rồi chuyển màn hình tuỳ theo đã đăng nhập hay chưa.
public class SplashActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        final SessionManager session = new SessionManager(this);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Class<?> target = session.isLoggedIn() ? MainActivity.class : LoginActivity.class;
            startActivity(new Intent(SplashActivity.this, target));
            finish(); // đóng Splash để nhấn Back không quay lại
        }, 2000);
    }
}
