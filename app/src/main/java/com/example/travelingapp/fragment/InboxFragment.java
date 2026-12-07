package com.example.travelingapp.fragment;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.travelingapp.activity.ChatActivity;
import com.example.travelingapp.activity.PhoneAuthActivity;
import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

import java.util.Locale;

public class InboxFragment extends Fragment {
    private SpecScreen screen;
    private LinearLayout list;
    private String filter = "";

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater,
            @Nullable ViewGroup parent, @Nullable Bundle state) {
        if (state != null) filter = state.getString("search", "");
        screen = new SpecScreen(requireContext(), "", null);
        screen.heading("Messages");
        screen.paragraph("Tìm cuộc trò chuyện về chuyến đi.");
        EditText search = new EditText(requireContext());
        search.setHint("Tìm cuộc trò chuyện");
        search.setSingleLine(true);
        search.setMinHeight(screen.dp(48));
        search.setText(filter);
        screen.body.addView(search, -1, -2);
        list = screen.column();
        screen.body.addView(list, -1, -2);
        PhoneAuthActivity.watch(search, () -> {
            filter = search.getText().toString();
            showConversations();
        });
        return screen.root;
    }

    @Override public void onResume() {
        super.onResume();
        showConversations();
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        state.putString("search", filter);
        super.onSaveInstanceState(state);
    }

    private void showConversations() {
        list.removeAllViews();
        String query = filter.trim().toLowerCase(Locale.ROOT);
        int user = new SessionManager(requireContext()).getUserId();
        try (DatabaseHelper db = new DatabaseHelper(requireContext())) {
            for (DatabaseHelper.DemoConversation thread : db.getDemoConversations(user)) {
                String title = ChatActivity.SUPPORT + "\n" + thread.subject;
                if (!title.toLowerCase(Locale.ROOT).contains(query)) continue;
                String unread = thread.bookingId == 0 && ChatActivity.welcomeUnread(requireContext(), user)
                        ? "\n1 chưa đọc" : "";
                list.addView(screen.button(title + "\n" + thread.preview + "\n" + thread.time + unread,
                        () -> startActivity(ChatActivity.open(requireContext(), thread.bookingId)), false), -1, -2);
            }
            if (list.getChildCount() == 0) list.addView(screen.text("Không có cuộc trò chuyện phù hợp.", 15, SpecScreen.MUTED, false));
        } catch (android.database.sqlite.SQLiteException error) {
            list.addView(screen.text("Không tải được cuộc trò chuyện.", 15, SpecScreen.MUTED, false));
            list.addView(screen.button("Retry", this::showConversations, false));
        }
    }

}
