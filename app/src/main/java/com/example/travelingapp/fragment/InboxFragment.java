package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.ChatActivity;
import com.example.travelingapp.activity.HostReportActivity;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.HostThread;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.ViText;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Locale;

// Các cuộc trò chuyện giữa khách và chủ nhà.
public class InboxFragment extends Fragment {
    private SpecScreen screen;
    private LinearLayout list;
    private boolean isHost;                          // chủ nhà: đổi chữ cho đúng vai
    private MaterialButton ask;

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        screen = new SpecScreen(requireContext(), "", null);
        screen.heading(getString(R.string.host_messages_title));
        list = screen.column();
        screen.body.addView(list, -1, -2);
        ask = screen.action("", () -> {
            // Chủ nhà chọn khách từ danh sách đơn khách đặt
            if (isHost) {
                startActivity(new Intent(requireContext(), HostReportActivity.class)
                        .putExtra(Constants.EXTRA_REPORT_MODE, Constants.REPORT_BOOKINGS));
            } else {
                pickBooking();
            }
        }, true);
        ask.setVisibility(View.GONE);
        return screen.root;
    }

    @Override public void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        int user = new SessionManager(requireContext()).getUserId();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(requireContext())) {
                User me = db.getUser(user);
                return new Object[]{db.getHostThreads(), me != null && Constants.ROLE_HOST.equals(me.role)};
            }
        }, loaded -> {
            @SuppressWarnings("unchecked")
            ArrayList<HostThread> hosts = (ArrayList<HostThread>) loaded[0];
            isHost = (Boolean) loaded[1];
            ask.setText(isHost ? "Nhắn khách từ đơn đặt" : "Nhắn chủ nhà về một đơn");
            ask.setVisibility(View.VISIBLE);
            showHostThreads(hosts);
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(requireActivity(), error);
                return;
            }
            list.removeAllViews();
            list.addView(screen.text("Không tải được cuộc trò chuyện.", 15, SpecScreen.MUTED, false));
            list.addView(screen.button("Thử lại", this::load, false));
        });
    }

    private void showHostThreads(ArrayList<HostThread> threads) {
        list.removeAllViews();
        for (HostThread thread : threads) {
            String role = thread.asHost ? "Khách hỏi · " : "Chủ nhà · ";
            addRow(thread.otherName, role + thread.listingName, thread.preview, thread.time,
                    thread.unread > 0 ? String.valueOf(thread.unread) : "",
                    () -> startActivity(ChatActivity.openHost(requireContext(), thread.listingId, thread.guestId)));
        }
        if (list.getChildCount() == 0) {
            empty(isHost ? "Chưa có khách nào nhắn tin."
                    : "Chưa có tin nhắn với chủ nhà. Mở một chỗ ở rồi bấm \"Nhắn chủ nhà\".");
        }
    }

    private void empty(String text) {
        TextView empty = screen.text(text, 15, SpecScreen.MUTED, false);
        empty.setPadding(0, screen.dp(24), 0, 0);
        empty.setGravity(Gravity.CENTER);
        list.addView(empty, -1, -2);
    }

    // "2026-12-10 09:30" -> hôm nay: "09:30", ngày khác: "10/12"
    private static String shortTime(String time) {
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
        if (time.length() < 10) return time;
        if (time.startsWith(today) && time.length() >= 16) return time.substring(11, 16);
        return time.substring(8, 10) + "/" + time.substring(5, 7);
    }

    // Một dòng: icon, tên + thời gian, (dòng phụ), tin cuối, nhãn số chưa đọc
    private void addRow(String title, String subtitle, String preview, String when, String mark, Runnable open) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(screen.shape(0xffffffff, 0xffdce4e7, 18));
        row.setPadding(screen.dp(14), screen.dp(12), screen.dp(14), screen.dp(12));

        ImageView icon = new ImageView(requireContext());
        icon.setImageResource(R.drawable.ic_tab_profile);
        icon.setColorFilter(SpecScreen.TEAL);
        icon.setBackground(screen.shape(SpecScreen.PALE, 0, 24));
        icon.setPadding(screen.dp(12), screen.dp(12), screen.dp(12), screen.dp(12));
        row.addView(icon, screen.dp(48), screen.dp(48));

        LinearLayout texts = screen.column();
        texts.setPadding(screen.dp(12), 0, 0, 0);
        LinearLayout top = new LinearLayout(requireContext());
        TextView name = screen.text(title, 15, SpecScreen.INK, true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        if (!when.isEmpty()) {
            TextView time = screen.text(shortTime(when), 12, SpecScreen.MUTED, false);
            time.setPadding(screen.dp(8), 0, 0, 0);
            top.addView(time);
        }
        texts.addView(top);
        if (!subtitle.isEmpty()) {
            TextView place = screen.text(subtitle, 12, SpecScreen.TEAL, false);
            place.setSingleLine(true);
            place.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(place);
        }
        LinearLayout bottom = new LinearLayout(requireContext());
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(0, screen.dp(3), 0, 0);
        TextView last = screen.text(preview, 13, SpecScreen.MUTED, false);
        last.setSingleLine(true);
        last.setEllipsize(TextUtils.TruncateAt.END);
        bottom.addView(last, new LinearLayout.LayoutParams(0, -2, 1));
        if (!mark.isEmpty()) {
            TextView badge = screen.text(mark, 11, 0xffffffff, true);
            badge.setBackground(screen.shape(requireContext().getColor(R.color.tv_danger), 0, 12));
            badge.setPadding(screen.dp(8), screen.dp(2), screen.dp(8), screen.dp(2));
            bottom.addView(badge);
        }
        texts.addView(bottom);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        row.setOnClickListener(view -> open.run());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(10), 0, 0);
        list.addView(row, params);
    }

    // Chọn một đơn của mình để mở cuộc trò chuyện riêng
    private void pickBooking() {
        int user = new SessionManager(requireContext()).getUserId();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(requireContext())) {
                return db.getBookingsPage(user, null, 0, 30);
            }
        }, bookings -> {
            if (bookings.isEmpty()) {
                Toast.makeText(requireContext(), "Bạn chưa có đơn đặt chỗ nào.", Toast.LENGTH_SHORT).show();
                return;
            }
            String[] names = new String[bookings.size()];
            for (int i = 0; i < names.length; i++) {
                Booking b = bookings.get(i);
                names[i] = b.listingName + "\n" + Booking.displayId(b.id) + " · " + b.checkIn + " · "
                        + ViText.bookingStatus(b.status);
            }
            new AlertDialog.Builder(requireContext())
                    .setTitle("Nhắn chủ nhà của đơn nào?")
                    .setItems(names, (dialog, which) ->
                            startActivity(ChatActivity.openHost(requireContext(), bookings.get(which).listingId, 0)))
                    .setNegativeButton("Đóng", null)
                    .show();
        });
    }
}
