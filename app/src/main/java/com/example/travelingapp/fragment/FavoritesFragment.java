package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.DetailActivity;
import com.example.travelingapp.adapter.ListingAdapter;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;

// Tab Favorites: những chỗ ở đã thả tim.
public class FavoritesFragment extends Fragment {

    private DatabaseHelper db;
    private ListingAdapter adapter;
    private int userId;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_simple_list, container, false);

        db = new DatabaseHelper(requireContext());
        userId = new SessionManager(requireContext()).getUserId();

        ((android.widget.TextView) view.findViewById(R.id.tvHeader)).setText(getString(R.string.favorites_title));

        ListView lv = view.findViewById(R.id.lvItems);
        adapter = new ListingAdapter(requireContext(), db, userId);
        lv.setAdapter(adapter);

        lv.setOnItemClickListener((parent, v, position, id) -> {
            Intent i = new Intent(getActivity(), DetailActivity.class);
            i.putExtra(Constants.EXTRA_LISTING_ID, (int) id);
            i.putExtra(Constants.EXTRA_CHECK_IN, DateUtil.addDays(1));
            i.putExtra(Constants.EXTRA_CHECK_OUT, DateUtil.addDays(2));
            i.putExtra(Constants.EXTRA_GUESTS, 2);
            startActivity(i);
        });
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        adapter.setData(db.getFavorites(userId)); // nạp lại mỗi lần mở tab
    }
}
