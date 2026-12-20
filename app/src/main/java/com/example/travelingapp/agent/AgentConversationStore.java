package com.example.travelingapp.agent;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;

/** Lịch sử trò chuyện lưu riêng theo tài khoản trên thiết bị. Các thao tác chạy trên luồng UI. */
public final class AgentConversationStore {
    private static final String PREFIX = "conversation:";
    private static final String LEGACY_MESSAGES = "messages";
    private static final String LEGACY_CONVERSATION = "previous";
    private static final Set<String> PENDING = new HashSet<>();

    public static final class Conversation {
        public final String id;
        public final String title;
        public final String preview;
        public final long updatedAt;
        public final JSONArray messages;

        private Conversation(String id, JSONObject data) {
            this.id = id;
            title = data.optString("title");
            preview = data.optString("preview");
            updatedAt = data.optLong("updatedAt");
            messages = data.optJSONArray("messages");
        }
    }

    private final String accountKey;
    private final SharedPreferences prefs;

    public AgentConversationStore(Context context, int userId) {
        accountKey = "agent_chat_" + userId;
        prefs = context.getSharedPreferences(accountKey, Context.MODE_PRIVATE);
        migrateLegacy();
    }

    public Conversation get(String id) {
        return decode(key(id), prefs.getString(key(id), null));
    }

    public ArrayList<Conversation> conversations() {
        ArrayList<Conversation> result = new ArrayList<>();
        prefs.getAll().forEach((key, value) -> {
            if (key.startsWith(PREFIX) && value instanceof String) {
                Conversation conversation = decode(key, (String) value);
                if (conversation != null) result.add(conversation);
            }
        });
        result.sort(Comparator.comparingLong((Conversation conversation) -> conversation.updatedAt).reversed());
        return result;
    }

    public void save(String id, JSONArray messages) {
        Conversation previous = get(id);
        String title = previous == null ? firstQuestion(messages) : previous.title;
        if (title.isEmpty()) return;
        prefs.edit().putString(key(id), encode(title, messages, System.currentTimeMillis())).apply();
    }

    public boolean isPending(String id) {
        return PENDING.contains(accountKey + ":" + id);
    }

    public boolean beginRequest(String id) {
        return PENDING.add(accountKey + ":" + id);
    }

    public void endRequest(String id) {
        PENDING.remove(accountKey + ":" + id);
    }

    public void observe(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    public void stopObserving(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    public static String key(String id) {
        return PREFIX + id;
    }

    private void migrateLegacy() {
        String saved = prefs.getString(LEGACY_MESSAGES, null);
        if (saved == null || get(LEGACY_CONVERSATION) != null) return;
        try {
            JSONArray messages = new JSONArray(saved);
            String title = firstQuestion(messages);
            if (!title.isEmpty()) {
                // Dữ liệu trước đây chưa ghi thời điểm; giữ nguyên tin nhắn và không gán ngày giả.
                prefs.edit().putString(key(LEGACY_CONVERSATION), encode(title, messages, 0))
                        .remove(LEGACY_MESSAGES).apply();
            }
        } catch (JSONException ignored) {
            // Giữ dữ liệu cũ nếu không đọc được.
        }
    }

    private static Conversation decode(String key, String raw) {
        if (raw == null) return null;
        try {
            Conversation conversation = new Conversation(key.substring(PREFIX.length()), new JSONObject(raw));
            return conversation.messages == null || conversation.title.isEmpty() ? null : conversation;
        } catch (JSONException error) {
            return null;
        }
    }

    private static String firstQuestion(JSONArray messages) {
        for (int i = 0; i < messages.length(); i++) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null || !message.optBoolean("user")) continue;
            String text = message.optString("text").trim();
            if (!text.isEmpty()) return text;
        }
        return "";
    }

    private static String encode(String title, JSONArray messages, long updatedAt) {
        String preview = title;
        for (int i = messages.length() - 1; i >= 0; i--) {
            JSONObject message = messages.optJSONObject(i);
            if (message == null || message.optBoolean("error")) continue;
            String text = message.optString("text").trim();
            if (!text.isEmpty()) {
                preview = text;
                break;
            }
        }
        try {
            return new JSONObject().put("title", title).put("preview", preview)
                    .put("updatedAt", updatedAt).put("messages", messages).toString();
        } catch (JSONException error) {
            throw new IllegalStateException("Không lưu được cuộc trò chuyện", error);
        }
    }
}
