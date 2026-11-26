package com.example.travelingapp.activity;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.example.travelingapp.R;
import com.example.travelingapp.fragment.MainPagerAdapter;
import com.example.travelingapp.util.Constants;
import com.google.android.material.bottomnavigation.BottomNavigationView;

// Màn hình chính: BottomNavigationView + ViewPager2 + 5 Fragment
// (xem DemoViewerPaperNNavigation.pdf)
public class MainActivity extends AppCompatActivity {

    private ViewPager2 viewPager;
    private BottomNavigationView bottomNav;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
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
            }
        });

        // Nếu được mở từ màn "Payment success" thì nhảy tới tab Bookings
        int openTab = getIntent().getIntExtra(Constants.EXTRA_OPEN_TAB, 0);
        viewPager.setCurrentItem(openTab, false);
    }
}
