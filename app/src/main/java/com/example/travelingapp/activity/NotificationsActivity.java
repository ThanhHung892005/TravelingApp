package com.example.travelingapp.activity;

import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.FeedItem;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;

import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class NotificationsActivity extends AppCompatActivity {
    private final ExecutorService reader = Executors.newSingleThreadExecutor();
    private SpecScreen screen;
    private int userId;
    private int restoreScroll;
    private int revision;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        if (state != null) restoreScroll = state.getInt("scroll");
    }

    @Override protected void onResume() {
        super.onResume();
        if (!currentSession()) {
            finish();
            return;
        }
        refresh(screen == null ? restoreScroll : screen.scroll.getScrollY(), null);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("scroll", screen == null ? restoreScroll : screen.scroll.getScrollY());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        reader.shutdownNow();
        super.onDestroy();
    }

    private boolean currentSession() {
        return userId > 0 && new SessionManager(this).getUserId() == userId;
    }

    private void refresh(int scrollY, String message) {
        int request = ++revision;
        int accountId = userId;
        SpecScreen loading = new SpecScreen(this, "Thông báo", this::finish);
        loading.heading("Cập nhật");
        ProgressBar progress = new ProgressBar(this);
        progress.setContentDescription("Đang tải thông báo");
        loading.body.addView(progress, loading.dp(32), loading.dp(32));
        setContentView(loading.root);
        reader.execute(() -> {
            try (ApiClient db = new ApiClient(getApplicationContext())) {
                ArrayList<FeedItem> items = db.getFeed(accountId);
                runOnUiThread(() -> {
                    if (canRender(request)) showFeed(items, scrollY, message);
                });
            } catch (ApiException error) {
                runOnUiThread(() -> {
                    if (error.status == 401) {
                        Net.defaultFail(this, error);
                        return;
                    }
                    if (canRender(request)) showReadError(scrollY, message);
                });
            }
        });
    }

    private boolean canRender(int request) {
        return !isDestroyed() && !isFinishing() && request == revision && currentSession();
    }

    private void showReadError(int scrollY, String message) {
        screen = new SpecScreen(this, "Thông báo", this::finish);
        screen.heading("Không tải được thông báo");
        screen.body.addView(screen.button("Thử lại", () -> refresh(scrollY, message), false));
        setContentView(screen.root);
    }

    private void showFeed(ArrayList<FeedItem> items, int scrollY, String message) {
        screen = new SpecScreen(this, "Thông báo", this::finish);
        screen.heading("Cập nhật");
        long unread = items.stream().filter(item -> item.unread).count();
        screen.paragraph(unread + " chưa đọc");
        if (message != null) {
            TextView feedback = screen.text(message, 15, SpecScreen.INK, false);
            feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            screen.body.addView(feedback);
        }
        if (items.isEmpty()) screen.paragraph("Bạn chưa có thông báo.");
        if (unread > 0) {
            screen.body.addView(screen.button("Đánh dấu đã đọc tất cả", () -> markRead(null), false));
        }
        String today = DateUtil.addDays(0);
        String lastGroup = null;
        for (FeedItem item : items) {
            String group = item.time != null && item.time.startsWith(today) ? "Hôm nay" : "Trước đó";
            if (!group.equals(lastGroup)) {
                TextView section = screen.text(group, 16, SpecScreen.INK, true);
                androidx.core.view.ViewCompat.setAccessibilityHeading(section, true);
                screen.body.addView(section);
                lastGroup = group;
            }
            addItem(item, group.equals("Hôm nay"));
        }
        setContentView(screen.root);
        SpecScreen active = screen;
        active.scroll.post(() -> active.scroll.scrollTo(0, scrollY));
    }

    private void addItem(FeedItem item, boolean today) {
        LinearLayout row = new LinearLayout(this);
        row.setMinimumHeight(screen.dp(56));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(screen.dp(12), screen.dp(10), screen.dp(12), screen.dp(10));
        row.setBackground(screen.shape(item.unread ? SpecScreen.PALE : 0xffffffff, 0xffdce4e7, 12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(8), 0, screen.dp(6));

        boolean cancellation = item.eventKey != null && item.eventKey.contains("cancelled:");
        TextView icon = screen.text(cancellation ? "×" : item.bookingId > 0 ? "✓" : "•", 18, SpecScreen.TEAL, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(screen.shape(0xffd4eef0, 0, 18));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(icon, screen.dp(36), screen.dp(36));

        LinearLayout text = screen.column();
        text.setPadding(screen.dp(12), 0, 0, 0);
        text.addView(screen.text(item.title, 15, SpecScreen.INK, true));
        text.addView(screen.text(item.body, 14, SpecScreen.MUTED, false));
        String timestamp = item.time == null ? "" : today && item.time.length() >= 16 ? item.time.substring(11, 16) : item.time;
        text.addView(screen.text(timestamp + (item.unread ? " · Chưa đọc" : ""), 12, SpecScreen.TEAL, false));
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        if (item.unread || item.bookingId > 0) {
            row.setOnClickListener(view -> markRead(item));
            row.setFocusable(true);
            row.setContentDescription(item.title + ". " + item.body + ". " + timestamp
                    + (item.unread ? ". Chưa đọc." : ". Đã đọc.")
                    + (item.bookingId > 0 ? " Mở đặt chỗ." : " Đánh dấu đã đọc."));
            text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
        screen.body.addView(row, params);
    }

    private void markRead(FeedItem item) {
        if (!currentSession()) return;
        int scrollY = screen.scroll.getScrollY();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                db.markFeedRead(userId, item == null ? -1 : item.id);
                // true = đơn của thông báo còn tồn tại
                return item != null && item.bookingId > 0 ? db.getOwnedBooking(userId, item.bookingId) != null : null;
            }
        }, bookingExists -> {
            if (bookingExists == null) {
                refresh(scrollY, null);
            } else if (bookingExists) {
                startActivity(BookingDetailsActivity.open(this, item.bookingId));
            } else {
                refresh(scrollY, "Đơn đặt chỗ của thông báo này không còn.");
            }
        }, error -> {
            if (error.status == 401) Net.defaultFail(this, error);
            else refresh(scrollY, "Không cập nhật được trạng thái đã đọc. Hãy thử lại.");
        });
    }
}
