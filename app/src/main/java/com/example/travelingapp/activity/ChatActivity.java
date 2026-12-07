package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.DemoMessage;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

public class ChatActivity extends AppCompatActivity {
    public static final String SUPPORT = "Hỗ trợ Travelling";
    private static final int PAGE_SIZE = 25;
    private int userId;
    private int bookingId;
    private EditText composer;
    private SpecScreen screen;
    private LinearLayout history;
    private MaterialButton older;
    private long beforeRowId = Long.MAX_VALUE;
    private String messageId;
    private String failedText;

    public static Intent open(Context context, int bookingId) {
        return new Intent(context, ChatActivity.class).putExtra(BookingDetailsActivity.BOOKING_ID, bookingId);
    }

    public static SharedPreferences drafts(Context context, int userId) {
        return context.getSharedPreferences("support_drafts_" + userId, Context.MODE_PRIVATE);
    }

    public static boolean welcomeUnread(Context context, int userId) {
        return userId > 0 && !context.getSharedPreferences("support_read_" + userId, MODE_PRIVATE)
                .getBoolean("welcome", false);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        bookingId = getIntent().getIntExtra(BookingDetailsActivity.BOOKING_ID, 0);
        SharedPreferences drafts = drafts(this, userId);
        String draft = state == null ? drafts.getString(draftKey(), "") : state.getString("draft", "");
        messageId = state == null ? drafts.getString(draftKey() + "_retry", null) : state.getString("messageId");
        failedText = messageId == null ? null : draft.trim();
        render(draft, failedText == null ? "" : "Không lưu được tin nhắn.");
    }

    private String draftKey() {
        return "thread_" + bookingId;
    }

    private void render(String draft, String error) {
        screen = new SpecScreen(this, SUPPORT, this::finish);
        beforeRowId = Long.MAX_VALUE;
        setContentView(screen.root);
        SpecScreen current = screen;
        screen.paragraph("Đang tải…");
        // Luồng 0 là hỗ trợ chung; luồng khác phải là đơn của mình (server kiểm tra)
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                if (bookingId == 0) return new Object[]{true, null};
                Booking booking = db.getOwnedBooking(userId, bookingId);
                return new Object[]{booking != null, booking};
            }
        }, found -> {
            if (screen != current) return;
            screen = new SpecScreen(this, SUPPORT, this::finish);
            beforeRowId = Long.MAX_VALUE;
            setContentView(screen.root);
            if (!(Boolean) found[0]) {
                screen.heading("Không có cuộc trò chuyện");
                composer = null;
                return;
            }
            Booking booking = (Booking) found[1];
            if (booking != null) screen.card("Đơn " + Booking.displayId(booking.id), booking.listingName);
            buildChat(draft, error);
        }, failure -> {
            if (failure.status == 401) {
                Net.defaultFail(this, failure);
                return;
            }
            screen.paragraph("Không tải được cuộc trò chuyện.");
            screen.body.addView(screen.button("Thử lại", () -> render(draft, error), false));
        });
    }

    private void buildChat(String draft, String error) {
        screen.paragraph("Trò chuyện demo. Tin nhắn được lưu trên máy chủ.");
        screen.card(SUPPORT, "Chúng tôi giúp gì cho chuyến đi của bạn?");
        older = screen.button("Tải tin nhắn cũ hơn", () -> loadHistory(false), false);
        screen.body.addView(older, -1, -2);
        history = screen.column();
        screen.body.addView(history, -1, -2);
        if (!error.isEmpty()) screen.paragraph(error);
        composer = new EditText(this);
        composer.setHint("Nhập tin nhắn…");
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        composer.setText(draft);
        composer.setMinHeight(screen.dp(48));
        screen.showFooter();
        screen.footer.addView(composer, -1, -2);
        MaterialButton send = screen.action(error.isEmpty() ? "Gửi" : "Gửi lại tin nhắn", this::send, true);
        Runnable validate = () -> send.setEnabled(!composer.getText().toString().trim().isEmpty());
        PhoneAuthActivity.watch(composer, validate);
        validate.run();
        loadHistory(true);
    }

    private void loadHistory(boolean latest) {
        long before = beforeRowId;
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getDemoMessages(userId, bookingId, before, PAGE_SIZE + 1);
            }
        }, messages -> showHistory(messages, latest), error -> older.setText("Không có lịch sử · Thử lại"));
    }

    private void showHistory(ArrayList<DemoMessage> messages, boolean latest) {
        boolean more = messages.size() > PAGE_SIZE;
        if (more) messages.remove(messages.size() - 1);
        if (!messages.isEmpty()) beforeRowId = messages.get(messages.size() - 1).rowId;
        Collections.reverse(messages);
        int contentBefore = screen.body.getHeight();
        int scrollBefore = screen.scroll.getScrollY();
        LinearLayout page = screen.column();
        history.addView(page, 0);
        for (DemoMessage message : messages) {
            LinearLayout bubble = screen.card(page, "Bạn", message.text);
            bubble.setBackground(screen.shape(SpecScreen.PALE, 0, 14));
            bubble.addView(screen.text(message.time + " · Đã lưu", 12, SpecScreen.MUTED, false));
        }
        older.setText("Tải tin nhắn cũ hơn");
        older.setVisibility(more ? View.VISIBLE : View.GONE);
        if (bookingId == 0) getSharedPreferences("support_read_" + userId, MODE_PRIVATE)
                .edit().putBoolean("welcome", true).apply();
        screen.scroll.post(() -> screen.scroll.scrollTo(0, latest
                ? screen.body.getHeight() : scrollBefore + screen.body.getHeight() - contentBefore));
    }

    private void send() {
        if (new SessionManager(this).getUserId() != userId) {
            finish();
            return;
        }
        String text = composer.getText().toString().trim();
        if (text.isEmpty()) return;
        if (!text.equals(failedText)) {
            messageId = UUID.randomUUID().toString();
            failedText = text;
        }
        saveDraft(text);
        String id = messageId;
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.saveDemoMessage(userId, bookingId, id, text);
            }
        }, saved -> {
            failedText = null;
            messageId = null;
            saveDraft("");
            render("", "");
        }, error -> {
            // Giữ nguyên messageId và bản nháp để gửi lại không bị trùng tin
            if (error.status == 401) Net.defaultFail(this, error);
            else render(text, "Không lưu được tin nhắn.");
        });
    }

    private void saveDraft(String draft) {
        SharedPreferences.Editor editor = drafts(this, userId).edit().putString(draftKey(), draft);
        editor.putString(draftKey() + "_retry", draft.trim().equals(failedText) ? messageId : null).apply();
    }

    @Override protected void onPause() {
        super.onPause();
        if (composer != null && new SessionManager(this).getUserId() == userId) {
            saveDraft(composer.getText().toString());
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        String draft = composer == null ? "" : composer.getText().toString();
        state.putString("draft", draft);
        if (draft.trim().equals(failedText)) state.putString("messageId", messageId);
        super.onSaveInstanceState(state);
    }
}
