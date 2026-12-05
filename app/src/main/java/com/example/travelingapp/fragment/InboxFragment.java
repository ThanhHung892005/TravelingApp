package com.example.travelingapp.fragment;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.util.SessionManager;

import java.util.ArrayList;
import java.util.Locale;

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
        ArrayList<String> items = db.getNotifications(userId);
        lv.setAdapter(new NotificationAdapter(items));
        TextView header = requireView().findViewById(R.id.tvHeader);
        header.setText(items.isEmpty() ? R.string.inbox_empty : R.string.inbox_title);
    }

    // Mỗi phần tử là "Tiêu đề\nNội dung\nThời gian" -> tách ra để đổ vào thẻ
    private class NotificationAdapter extends BaseAdapter {
        private final ArrayList<String> items;

        NotificationAdapter(ArrayList<String> items) { this.items = items; }

        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override
        public View getView(int position, View view, ViewGroup parent) {
            if (view == null) {
                view = getLayoutInflater().inflate(R.layout.item_notification, parent, false);
            }
            String item = items.get(position);
            int first = item.indexOf('\n');
            int last = item.lastIndexOf('\n');
            String title = item.substring(0, first);
            ((TextView) view.findViewById(R.id.tvNotifTitle)).setText(title);
            ((TextView) view.findViewById(R.id.tvNotifContent)).setText(item.substring(first + 1, last));
            ((TextView) view.findViewById(R.id.tvNotifTime)).setText(item.substring(last + 1));

            // Chọn biểu tượng và màu theo tiêu đề: huỷ/từ chối, thành công, còn lại
            String lower = title.toLowerCase(Locale.ROOT);
            int icon = R.drawable.ic_notif_info;
            int color = 0xFF00838F;
            if (lower.contains("huỷ") || lower.contains("từ chối")) {
                icon = R.drawable.ic_notif_cancel;
                color = 0xFFC62828;
            } else if (lower.contains("thành công") || lower.contains("duyệt")) {
                icon = R.drawable.ic_notif_ok;
                color = 0xFF2E7D32;
            }
            ImageView img = view.findViewById(R.id.imgNotif);
            img.setImageResource(icon);
            img.setImageTintList(ColorStateList.valueOf(color));
            img.setBackgroundTintList(ColorStateList.valueOf((color & 0x00FFFFFF) | 0x1F000000));
            return view;
        }
    }
}
