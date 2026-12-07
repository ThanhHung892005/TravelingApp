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
            if (session.isLoggedIn()) {
                try (DatabaseHelper db = new DatabaseHelper(this)) {
                    User user = db.getUser(session.getUserId());
                    if (user == null || user.locked) {
                        session.logout();
                        target = new Intent(this, PhoneAuthActivity.class);
                    } else {
                        target = RoleUtil.sessionHome(this, user, 0);
                    }
                }
            }
            startActivity(target);
            finish(); // đóng Splash để nhấn Back không quay lại
        }, 2000);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
