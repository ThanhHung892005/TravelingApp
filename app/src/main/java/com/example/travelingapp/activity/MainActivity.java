package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.travelingapp.R;
import com.example.travelingapp.fragment.MainPagerAdapter;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.SessionManager;
import com.google.android.material.bottomnavigation.BottomNavigationView;

// Màn hình chính: BottomNavigationView + ViewPager2 + 5 Fragment
// (xem DemoViewerPaperNNavigation.pdf)
public class MainActivity extends AppCompatActivity {

    private ViewPager2 viewPager;
    private BottomNavigationView bottomNav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        SessionManager session = new SessionManager(this);
        if (!session.isLoggedIn()) {   // chưa đăng nhập (hoặc phiên đã xoá) -> về màn đăng nhập
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_main);

        viewPager = findViewById(R.id.viewPager);
        bottomNav = findViewById(R.id.bottomNav);

        viewPager.setAdapter(new MainPagerAdapter(this));
        viewPager.setOffscreenPageLimit(4); // giữ sẵn cả 5 tab

        // Bấm tab dưới -> chuyển trang ViewPager
        bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_search) viewPager.setCurrentItem(0, false);
            else if (id == R.id.nav_favorites) viewPager.setCurrentItem(1, false);
            else if (id == R.id.nav_bookings) viewPager.setCurrentItem(2, false);
            else if (id == R.id.nav_inbox) viewPager.setCurrentItem(3, false);
            else if (id == R.id.nav_profile) viewPager.setCurrentItem(4, false);
            return true;
        });

        // Vuốt ViewPager -> đổi tab được chọn bên dưới
        viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                bottomNav.getMenu().getItem(position).setChecked(true);
                moveDot(position, true);
                viewPager.setAlpha(0.3f);
                viewPager.setTranslationY(24f);
                viewPager.animate().alpha(1f).translationY(0f).setDuration(260).start();
            }
        });
        // Đặt chấm ngay khi thanh tab đã đo xong kích thước
        bottomNav.post(() -> moveDot(viewPager.getCurrentItem(), false));

        // Nếu được mở từ màn "Payment success" thì nhảy tới tab Bookings
        int openTab = getIntent().getIntExtra(Constants.EXTRA_OPEN_TAB, 0);
        viewPager.setCurrentItem(openTab, false);

        // Hỏi server: Admin không dùng màn này; bị khoá/hết phiên thì Net tự về đăng nhập
        Net.run(this, () -> new ApiClient(this).getMe(), me -> {
            if (Constants.ROLE_ADMIN.equals(me.role)) {
                startActivity(new Intent(this, AdminRequestsActivity.class));
                finish();
            }
        });
    }

    // Chấm vàng nằm giữa tab thứ position (5 tab chia đều chiều rộng thanh)
    private void moveDot(int position, boolean animate) {
        View dot = findViewById(R.id.navDot);
        if (dot == null || bottomNav.getWidth() == 0) return;
        float x = bottomNav.getWidth() / 5f * (position + 0.5f) - dot.getWidth() / 2f;
        if (animate) dot.animate().translationX(x).setDuration(220).start();
        else dot.setTranslationX(x);
    }
}
