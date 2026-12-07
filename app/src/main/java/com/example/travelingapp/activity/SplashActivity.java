package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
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
            if (!session.isLoggedIn()) {
                open(LoginActivity.class);
                return;
            }
            // Hỏi server vai trò hiện tại: Admin vào màn riêng; hết phiên/bị khoá thì về đăng nhập
            Net.run(this, () -> new ApiClient(this).getMe(),
                    u -> open(RoleUtil.homeActivity(u.role)),
                    e -> {
                        if (e.status == 401) session.logout();
                        else Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                        open(LoginActivity.class);
                    });
        }, 2000);
    }

    private void open(Class<?> target) {
        startActivity(new Intent(SplashActivity.this, target));
        finish(); // đóng Splash để nhấn Back không quay lại
    }
}
