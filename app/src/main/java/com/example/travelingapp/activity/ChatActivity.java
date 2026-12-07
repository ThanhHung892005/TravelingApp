package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteException;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.db.DatabaseHelper;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

public class ChatActivity extends AppCompatActivity {
    public static final String SUPPORT = "Travelling Support";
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
        render(draft, failedText == null ? "" : "Message could not be saved.");
    }

    private String draftKey() {
        return "thread_" + bookingId;
    }

    private void render(String draft, String error) {
        screen = new SpecScreen(this, SUPPORT, this::finish);
        beforeRowId = Long.MAX_VALUE;
        setContentView(screen.root);
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            if (!db.hasDemoThread(userId, bookingId)) {
                screen.heading("Conversation unavailable");
                composer = null;
                return;
            }
            Booking booking = db.getOwnedBooking(userId, bookingId);
            if (booking != null) screen.card("Booking #" + Booking.displayId(booking.id), booking.listingName);
        } catch (SQLiteException failure) {
            screen.paragraph("Conversation could not be loaded.");
            screen.body.addView(screen.button("Retry", () -> render(draft, error), false));
            return;
        }
        screen.paragraph("Demo conversation. Messages stay on this device.");
        screen.card(SUPPORT, "How can we help with your trip?");
        older = screen.button("Load older messages", () -> loadHistory(false), false);
        screen.body.addView(older, -1, -2);
        history = screen.column();
        screen.body.addView(history, -1, -2);
        if (!error.isEmpty()) screen.paragraph(error);
        composer = new EditText(this);
        composer.setHint("Type a message…");
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        composer.setText(draft);
        composer.setMinHeight(screen.dp(48));
        screen.showFooter();
        screen.footer.addView(composer, -1, -2);
        MaterialButton send = screen.action(error.isEmpty() ? "Send" : "Retry message", this::send, true);
        Runnable validate = () -> send.setEnabled(!composer.getText().toString().trim().isEmpty());
        PhoneAuthActivity.watch(composer, validate);
        validate.run();
        loadHistory(true);
    }

    private void loadHistory(boolean latest) {
        ArrayList<DatabaseHelper.DemoMessage> messages;
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            messages = db.getDemoMessages(userId, bookingId, beforeRowId, PAGE_SIZE + 1);
        } catch (SQLiteException error) {
            older.setText("History unavailable · Retry");
            return;
        }
        boolean more = messages.size() > PAGE_SIZE;
        if (more) messages.remove(messages.size() - 1);
        if (!messages.isEmpty()) beforeRowId = messages.get(messages.size() - 1).rowId;
        Collections.reverse(messages);
        int contentBefore = screen.body.getHeight();
        int scrollBefore = screen.scroll.getScrollY();
        LinearLayout page = screen.column();
        history.addView(page, 0);
        for (DatabaseHelper.DemoMessage message : messages) {
            LinearLayout bubble = screen.card(page, "You", message.text);
            bubble.setBackground(screen.shape(SpecScreen.PALE, 0, 14));
            bubble.addView(screen.text(message.time + " · Saved locally", 12, SpecScreen.MUTED, false));
        }
        older.setText("Load older messages");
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
        try (DatabaseHelper db = new DatabaseHelper(this)) {
            if (db.saveDemoMessage(userId, bookingId, messageId, text)) {
                failedText = null;
                messageId = null;
                saveDraft("");
                render("", "");
                return;
            }
        } catch (SQLiteException ignored) {
            // Keep the same client ID and draft when retrying.
        }
        render(text, "Message could not be saved.");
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
