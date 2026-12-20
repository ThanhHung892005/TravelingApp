package com.example.travelingapp.activity;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.agent.AgentConversationStore;
import com.example.travelingapp.util.MarkdownLite;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public class AgentChatHistoryActivity extends AppCompatActivity {
    private int userId;
    private AgentConversationStore store;
    private SpecScreen screen;
    private LinearLayout conversations;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        if (userId <= 0) {
            finish();
            return;
        }
        store = new AgentConversationStore(this, userId);
        screen = new SpecScreen(this, getString(R.string.assistant_title), this::finish);
        screen.heading(getString(R.string.assistant_history_title));
        conversations = screen.column();
        screen.body.addView(conversations, -1, -2);
        screen.action(getString(R.string.assistant_new_conversation),
                () -> openConversation(UUID.randomUUID().toString()), true);
        setContentView(screen.root);
    }

    @Override protected void onStart() {
        super.onStart();
        if (!currentAccount()) {
            finish();
            return;
        }
        store.observe(historyListener);
        showConversations();
    }

    @Override protected void onStop() {
        if (store != null) store.stopObserving(historyListener);
        super.onStop();
    }

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener historyListener =
            (prefs, key) -> showConversations();

    private boolean currentAccount() {
        return userId > 0 && userId == new SessionManager(this).getUserId();
    }

    private void openConversation(String id) {
        if (currentAccount()) startActivity(AgentChatActivity.open(this, id));
    }

    private void showConversations() {
        if (!currentAccount()) return;
        conversations.removeAllViews();
        ArrayList<AgentConversationStore.Conversation> history = store.conversations();
        if (history.isEmpty()) {
            TextView empty = screen.text(getString(R.string.assistant_history_empty), 15, SpecScreen.MUTED, false);
            empty.setPadding(0, screen.dp(12), 0, 0);
            conversations.addView(empty, -1, -2);
            return;
        }
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy · HH:mm", Locale.forLanguageTag("vi-VN"));
        for (AgentConversationStore.Conversation conversation : history) {
            LinearLayout card = screen.card(conversations, conversation.title, null);
            limitLines((TextView) card.getChildAt(0), 2);
            if (!conversation.title.equals(conversation.preview)) {
                TextView preview = screen.text(MarkdownLite.toPlain(conversation.preview), 14, SpecScreen.MUTED, false);
                limitLines(preview, 2);
                card.addView(preview, -1, -2);
            }
            if (conversation.updatedAt > 0) {
                TextView date = screen.text(dateFormat.format(new Date(conversation.updatedAt)), 12, SpecScreen.MUTED, false);
                date.setPadding(0, screen.dp(6), 0, 0);
                card.addView(date, -1, -2);
            }
            card.setFocusable(true);
            card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            card.setOnClickListener(view -> openConversation(conversation.id));
        }
    }

    private static void limitLines(TextView text, int maxLines) {
        text.setMaxLines(maxLines);
        text.setEllipsize(TextUtils.TruncateAt.END);
    }
}
