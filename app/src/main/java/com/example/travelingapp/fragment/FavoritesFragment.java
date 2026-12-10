package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.DetailActivity;
import com.example.travelingapp.activity.MainActivity;
import com.example.travelingapp.adapter.ListingAdapter;
import com.example.travelingapp.model.Listing;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.TripState;
import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.HashSet;

// Tab Favorites: những chỗ ở đã thả tim, mới lưu đứng đầu.
public class FavoritesFragment extends Fragment {

    private ApiClient api;
    private ListingAdapter adapter;
    private ArrayList<Listing> items = new ArrayList<>();
    private TextView tvCount;
    private View emptyBox;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_favorites, container, false);
        api = new ApiClient(requireContext());
        tvCount = view.findViewById(R.id.tvFavoriteCount);
        emptyBox = view.findViewById(R.id.emptyBox);
        view.findViewById(R.id.btnExplore).setOnClickListener(v -> ((MainActivity) requireActivity()).openTab(0));

        ListView lv = view.findViewById(R.id.lvItems);
        final int side = Math.round(16 * getResources().getDisplayMetrics().density);
        adapter = new ListingAdapter(requireActivity(), api) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                row.setPadding(side, row.getPaddingTop(), side, row.getPaddingBottom());
                return row;
            }

            @Override
            protected void onToggled(Listing l, boolean nowFavorite) {
                if (!nowFavorite) remove(l);
            }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((parent, v, position, id) -> {
            Intent i = new Intent(getActivity(), DetailActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, (int) id);
            i.putExtra(Constants.EXTRA_CHECK_IN, TripState.checkIn());
            i.putExtra(Constants.EXTRA_CHECK_OUT, TripState.checkOut());
            i.putExtra(Constants.EXTRA_GUESTS, TripState.guests);
            i.putExtra(Constants.EXTRA_CHILDREN, TripState.children);
            startActivity(i);
        });
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        load();   // nạp lại mỗi lần mở tab
    }

    private void load() {
        Net.run(this, () -> api.getFavorites(), list -> {
            items = list;
            show();
        });
    }

    // Mọi chỗ ở ở đây đều đã thích nên tim sáng hết
    private void show() {
        HashSet<Integer> ids = new HashSet<>();
        for (Listing l : items) ids.add(l.id);
        adapter.setData(items, ids);
        emptyBox.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        tvCount.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        tvCount.setText(getString(R.string.result_count, items.size()));
    }

    // Bỏ tim: thẻ biến mất ngay, có nút hoàn tác phòng khi lỡ tay
    private void remove(Listing l) {
        View root = getView();
        if (root == null) return;
        items.remove(l);
        show();
        Snackbar.make(root, R.string.favorite_removed, Snackbar.LENGTH_LONG)
                .setAction(R.string.undo, v -> Net.run(this, () -> api.toggleFavorite(l.id), added -> load()))
                .show();
    }
}
