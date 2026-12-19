package com.example.travelingapp.fragment;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;

// Quyết định mỗi vị trí trang là Fragment nào.
public class MainPagerAdapter extends FragmentStateAdapter {

    public MainPagerAdapter(@NonNull FragmentActivity activity) {
        super(activity);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        switch (position) {
            case 1:  return new FavoritesFragment();
            case 2:  return new BookingsFragment();
            case 3:  return new NotificationsFragment();
            case 4:  return new ProfileFragment();
            default: return new SearchFragment();
        }
    }

    @Override
    public int getItemCount() {
        return 5;
    }
}
