package com.example.travelingapp.fragment;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;

// Adapter cho ViewPager2 ảnh: giống MainPagerAdapter nhưng mỗi trang là 1 ảnh.
public class ImageSliderAdapter extends FragmentStateAdapter {

    private final String[] imageNames;

    public ImageSliderAdapter(@NonNull FragmentActivity activity, String[] imageNames) {
        super(activity);
        this.imageNames = imageNames;
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        return ImageFragment.newInstance(imageNames[position]);
    }

    @Override
    public int getItemCount() {
        return imageNames.length;
    }
}
