package com.example.travelingapp.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

// Một trang ảnh trong thư viện ảnh của màn chi tiết (mỗi trang là 1 Fragment chứa 1 ImageView).
public class ImageFragment extends Fragment {

    private static final String ARG_NAME = "image_name";

    // Tạo Fragment kèm tên ảnh (cách truyền dữ liệu chuẩn cho Fragment: setArguments)
    public static ImageFragment newInstance(String imageName) {
        ImageFragment f = new ImageFragment();
        Bundle b = new Bundle();
        b.putString(ARG_NAME, imageName);
        f.setArguments(b);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        ImageView iv = new ImageView(requireContext());
        iv.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setContentDescription("Open photos");
        if (requireActivity() instanceof com.example.travelingapp.activity.DetailActivity) {
            iv.setOnClickListener(v -> ((com.example.travelingapp.activity.DetailActivity) requireActivity()).openGallery());
        }

        String name = getArguments() != null ? getArguments().getString(ARG_NAME) : "";
        int resId = getResources().getIdentifier(name, "drawable", requireContext().getPackageName());
        iv.setImageResource(resId != 0 ? resId : android.R.drawable.ic_menu_gallery);
        return iv;
    }
}
