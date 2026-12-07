package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Anim;
import com.example.travelingapp.util.RoleUtil;
import com.example.travelingapp.util.SessionManager;

// Màn hình chào: hiện logo 2 giây rồi chuyển màn hình tuỳ theo đã đăng nhập hay chưa.
public class SplashActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        Anim.pop(findViewById(R.id.imgLogo));
        Anim.riseIn(findViewById(R.id.tvBrand), 4);

        final SessionManager session = new SessionManager(this);

        handler.postDelayed(() -> {
            Intent target = new Intent(this, OnboardingActivity.completed(this)
                    ? PhoneAuthActivity.class : OnboardingActivity.class);
            if (!session.isLoggedIn()) {
                go(target);
                return;
            }
            // Hỏi server xem phiên còn hợp lệ (tài khoản có thể đã bị khoá) rồi mới chọn màn hình
            Net.run(this, () -> {
                try (ApiClient db = new ApiClient(this)) {
                    return db.getUser(session.getUserId());
                }
            }, user -> {
                if (user == null || user.locked) {
                    session.logout();
                    go(new Intent(this, PhoneAuthActivity.class));
                } else {
                    go(RoleUtil.sessionHome(this, user, 0));
                }
            }, error -> {
                if (error.status == 401) {
                    session.logout();
                    go(new Intent(this, PhoneAuthActivity.class));
                } else {   // mất mạng: vào màn chính, các tab sẽ báo lỗi và cho thử lại
                    go(new Intent(this, MainActivity.class));
                }
            });
        }, 2000);
    }

    private void go(Intent target) {
        startActivity(target);
        finish(); // đóng Splash để nhấn Back không quay lại
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
