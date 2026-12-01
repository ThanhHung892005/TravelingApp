package com.example.travelingapp.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.util.SessionManager;

// Tab Inbox: thông báo hệ thống (xác nhận đặt phòng, huỷ phòng...). Chat thật không làm.
public class InboxFragment extends Fragment {

    private DatabaseHelper db;
    private int userId;
    private ListView lv;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_simple_list, container, false);

        db = new DatabaseHelper(requireContext());
        userId = new SessionManager(requireContext()).getUserId();

        ((TextView) view.findViewById(R.id.tvHeader)).setText(getString(R.string.inbox_title));
        lv = view.findViewById(R.id.lvItems);
        return view;
    }

    @Override
    public void onResume() {
        super.onResume();
        lv.setAdapter(new ArrayAdapter<>(requireContext(),
                R.layout.item_text_card, db.getNotifications(userId)));
    }
}
