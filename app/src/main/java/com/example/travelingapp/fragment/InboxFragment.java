package com.example.travelingapp.fragment;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.R;
import com.example.travelingapp.activity.AgentChatActivity;
import com.example.travelingapp.activity.ChatActivity;
import com.example.travelingapp.activity.HostReportActivity;
import com.example.travelingapp.model.User;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.DemoConversation;
import com.example.travelingapp.model.HostThread;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.TextWatch;
import com.example.travelingapp.util.ViText;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Locale;

// Hộp thư 2 ô: Trợ lý AI (chatbot của app) và Chủ nhà (nhắn tin giữa khách với chủ nhà)
public class InboxFragment extends Fragment {
    private SpecScreen screen;
    private LinearLayout list;
    private EditText search;
    private ArrayList<DemoConversation> threads;     // ô Trợ lý AI
    private ArrayList<HostThread> hostThreads;       // ô Chủ nhà
    private boolean hostTab;
    private boolean isHost;                          // chủ nhà: đổi chữ cho đúng vai
    private TextView aiTab;
    private TextView ownerTab;
    private MaterialButton ask;
    private String filter = "";

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        if (state != null) {
            filter = state.getString("search", "");
            hostTab = state.getBoolean("hostTab");
        }
        screen = new SpecScreen(requireContext(), "", null);
        screen.heading("Tin nhắn");
        LinearLayout tabs = new LinearLayout(requireContext());
        tabs.setBackground(screen.shape(0xffeef2f3, 0, 24));
        tabs.setPadding(screen.dp(4), screen.dp(4), screen.dp(4), screen.dp(4));
        aiTab = tab(tabs, false);
        ownerTab = tab(tabs, true);
        LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(-1, -2);
        tabParams.setMargins(0, screen.dp(12), 0, screen.dp(12));
        screen.body.addView(tabs, tabParams);
        search = new EditText(requireContext());
        search.setHint("Tìm theo tên, chỗ ở, nội dung");
        search.setTextSize(15);
        search.setSingleLine(true);
        search.setMinHeight(screen.dp(48));
        search.setBackground(screen.shape(0xfff2f5f6, 0, 24));
        search.setPadding(screen.dp(18), 0, screen.dp(18), 0);
        search.setText(filter);
        screen.body.addView(search, -1, -2);
        list = screen.column();
        screen.body.addView(list, -1, -2);
        ask = screen.action("", () -> {
            // Chủ nhà chọn khách từ danh sách đơn khách đặt
            if (hostTab && isHost) {
                startActivity(new Intent(requireContext(), HostReportActivity.class)
                        .putExtra(Constants.EXTRA_REPORT_MODE, Constants.REPORT_BOOKINGS));
            } else {
                pickBooking();
            }
        }, true);
        showTabs();
        // Lọc trên danh sách đã tải, không gọi lại server mỗi lần gõ
        TextWatch.on(search, () -> {
            filter = search.getText().toString();
            showThreads();
        });
        return screen.root;
    }

    @Override public void onResume() {
        super.onResume();
        load();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("search", filter);
        state.putBoolean("hostTab", hostTab);
        super.onSaveInstanceState(state);
    }

    private void load() {
        int user = new SessionManager(requireContext()).getUserId();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(requireContext())) {
                User me = db.getUser(user);
                return new Object[]{db.getDemoConversations(user), db.getHostThreads(),
                        me != null && Constants.ROLE_HOST.equals(me.role)};
            }
        }, loaded -> {
            @SuppressWarnings("unchecked")
            ArrayList<DemoConversation> ai = (ArrayList<DemoConversation>) loaded[0];
            @SuppressWarnings("unchecked")
            ArrayList<HostThread> hosts = (ArrayList<HostThread>) loaded[1];
            threads = ai;
            isHost = (Boolean) loaded[2];
            hostThreads = hosts;
            showTabs();
            showThreads();
        }, error -> {
            if (error.status == 401) {
                Net.defaultFail(requireActivity(), error);
                return;
            }
            list.removeAllViews();
            // Trợ lý du lịch tự gọi server riêng, không cần danh sách tin nhắn: vẫn cho mở khi danh sách tải lỗi
            if (!hostTab) addTravelAssistantRow();
            list.addView(screen.text("Không tải được cuộc trò chuyện.", 15, SpecScreen.MUTED, false));
            list.addView(screen.button("Thử lại", this::load, false));
        });
    }

    private TextView tab(LinearLayout tabs, boolean host) {
        TextView tab = screen.text("", 15, SpecScreen.INK, true);
        tab.setGravity(Gravity.CENTER);
        tab.setMinHeight(screen.dp(44));
        tab.setOnClickListener(view -> {
            hostTab = host;
            showTabs();
            showThreads();
        });
        tabs.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        return tab;
    }

    private void showTabs() {
        int unread = 0;
        if (hostThreads != null) for (HostThread thread : hostThreads) unread += thread.unread;
        aiTab.setText("Trợ lý AI");
        String name = isHost ? "Khách của tôi" : "Chủ nhà";
        ownerTab.setText(unread > 0 ? name + " (" + unread + ")" : name);
        for (TextView tab : new TextView[]{aiTab, ownerTab}) {
            boolean selected = (tab == ownerTab) == hostTab;
            tab.setBackground(selected ? screen.shape(0xffffffff, 0, 20) : null);
            tab.setTextColor(selected ? SpecScreen.TEAL : SpecScreen.MUTED);
            tab.setSelected(selected);
        }
        ask.setText(!hostTab ? "Hỏi trợ lý về một đơn"
                : isHost ? "Nhắn khách từ đơn đặt" : "Nhắn chủ nhà về một đơn");
    }

    private void showHostThreads() {
        String query = plain(filter.trim());
        for (HostThread thread : hostThreads) {
            if (!plain(thread.otherName + " " + thread.listingName + " " + thread.preview).contains(query)) continue;
            String role = thread.asHost ? "Khách hỏi · " : "Chủ nhà · ";
            addRow(thread.otherName, role + thread.listingName, thread.preview, thread.time,
                    R.drawable.ic_tab_profile, false, thread.unread > 0 ? String.valueOf(thread.unread) : "",
                    () -> startActivity(ChatActivity.openHost(requireContext(), thread.listingId, thread.guestId)));
        }
        if (list.getChildCount() == 0) {
            empty(!filter.trim().isEmpty() ? "Không có cuộc trò chuyện phù hợp."
                    : isHost ? "Chưa có khách nào nhắn tin."
                    : "Chưa có tin nhắn với chủ nhà. Mở một chỗ ở rồi bấm \"Nhắn chủ nhà\".");
        }
    }

    private void empty(String text) {
        TextView empty = screen.text(text, 15, SpecScreen.MUTED, false);
        empty.setPadding(0, screen.dp(24), 0, 0);
        empty.setGravity(Gravity.CENTER);
        list.addView(empty, -1, -2);
    }

    private void showThreads() {
        if (threads == null) return;
        list.removeAllViews();
        if (hostTab) {
            showHostThreads();
            return;
        }
        String query = plain(filter.trim());
        int user = new SessionManager(requireContext()).getUserId();
        boolean unread = ChatActivity.welcomeUnread(requireContext(), user);
        DemoConversation support = null;
        ArrayList<DemoConversation> byBooking = new ArrayList<>();
        for (DemoConversation thread : threads) {
            String all = ChatActivity.SUPPORT + " " + thread.subject + " " + thread.preview;
            if (!plain(all).contains(query)) continue;
            if (thread.bookingId == 0) support = thread;
            else byBooking.add(thread);
        }
        // Trợ lý du lịch AI thật (server + Gemini). Admin không có tab Hộp thư nên không cần kiểm tra vai trò ở đây.
        if (plain("Trợ lý du lịch AI tìm chỗ ở báo giá đơn đặt").contains(query)) addTravelAssistantRow();
        if (support != null) {
            // Chưa từng nhắn thì không thêm "Bạn:" vào lời mời
            addAiRow(support, ChatActivity.SUPPORT, support.time.isEmpty()
                    ? "Hỏi về chuyến đi của bạn" : support.preview, unread);
        }
        if (!byBooking.isEmpty()) {
            TextView label = screen.text("Theo đơn đặt chỗ", 14, SpecScreen.MUTED, true);
            label.setPadding(screen.dp(4), screen.dp(16), 0, 0);
            list.addView(label);
            for (DemoConversation thread : byBooking) addAiRow(thread, thread.subject, thread.preview, false);
        }
        if (list.getChildCount() == 0) empty("Không có cuộc trò chuyện phù hợp.");
    }

    /** Dòng "Trợ lý du lịch" (AgentChatActivity); dùng cả khi tải danh sách thành công lẫn lỗi. */
    private void addTravelAssistantRow() {
        addRow("Trợ lý du lịch", "AI · tìm chỗ ở, báo giá, đơn đặt, chính sách", "Hỏi bằng lời của bạn", "",
                R.drawable.ic_tab_search, true, "",
                () -> startActivity(new Intent(requireContext(), AgentChatActivity.class)));
    }

    private void addAiRow(DemoConversation thread, String title, String preview, boolean unread) {
        boolean general = thread.bookingId == 0;
        addRow(title, "", preview, thread.time, general ? R.drawable.ic_tab_inbox : R.drawable.ic_tab_bookings,
                general, unread ? "Mới" : "",
                () -> startActivity(ChatActivity.open(requireContext(), thread.bookingId)));
    }

    // "2026-12-10 09:30" -> hôm nay: "09:30", ngày khác: "10/12"
    private static String shortTime(String time) {
        String today = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new java.util.Date());
        if (time.length() < 10) return time;
        if (time.startsWith(today) && time.length() >= 16) return time.substring(11, 16);
        return time.substring(8, 10) + "/" + time.substring(5, 7);
    }

    private static String plain(String text) {
        return ViText.stripAccents(text).toLowerCase(Locale.ROOT);
    }

    // Một dòng: icon, tên + thời gian, (dòng phụ), tin cuối, nhãn số chưa đọc
    private void addRow(String title, String subtitle, String preview, String when, int image,
                        boolean filled, String mark, Runnable open) {
        LinearLayout row = new LinearLayout(requireContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(screen.shape(0xffffffff, 0xffdce4e7, 18));
        row.setPadding(screen.dp(14), screen.dp(12), screen.dp(14), screen.dp(12));

        ImageView icon = new ImageView(requireContext());
        icon.setImageResource(image);
        icon.setColorFilter(filled ? 0xffffffff : SpecScreen.TEAL);
        icon.setBackground(screen.shape(filled ? SpecScreen.TEAL : SpecScreen.PALE, 0, 24));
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
                    .setTitle(hostTab ? "Nhắn chủ nhà của đơn nào?" : "Hỏi về đơn nào?")
                    .setItems(names, (dialog, which) ->
                            startActivity(hostTab
                                    ? ChatActivity.openHost(requireContext(), bookings.get(which).listingId, 0)
                                    : ChatActivity.open(requireContext(), bookings.get(which).id)))
                    .setNegativeButton("Đóng", null)
                    .show();
        });
    }
}
