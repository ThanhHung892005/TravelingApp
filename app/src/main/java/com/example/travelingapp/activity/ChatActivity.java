package com.example.travelingapp.activity;

import com.example.travelingapp.util.TextWatch;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.TextView;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.model.DemoMessage;
import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.HostThread;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;

public class ChatActivity extends AppCompatActivity {
    public static final String SUPPORT = "Trợ lý AI";
    private static final String LISTING = "chat_listing";   // > 0: đang nhắn giữa khách và chủ nhà
    private static final String GUEST = "chat_guest";       // 0: chính tôi là khách
    private static final long POLL_MS = 5000;
    private static final int PAGE_SIZE = 25;
    private int userId;
    private int bookingId;
    private EditText composer;
    private SpecScreen screen;
    private LinearLayout history;
    private MaterialButton older;
    private MaterialButton send;
    private TextView status;
    private boolean sending;
    private int listingId;
    private int guestId;
    private HostThread thread;       // thông tin cuộc trò chuyện với chủ nhà / khách
    private long newestRowId;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // Chưa có đẩy tin: đang mở màn chat chủ nhà thì hỏi server mỗi 5 giây
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (history != null && thread != null && !sending) checkNew();
            ui.postDelayed(this, POLL_MS);
        }
    };
    private long beforeRowId = Long.MAX_VALUE;
    private String messageId;
    private String failedText;

    public static Intent open(Context context, int bookingId) {
        return new Intent(context, ChatActivity.class).putExtra(BookingDetailsActivity.BOOKING_ID, bookingId);
    }

    public static Intent openHost(Context context, int listingId, int guestId) {
        return new Intent(context, ChatActivity.class).putExtra(LISTING, listingId).putExtra(GUEST, guestId);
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
        listingId = getIntent().getIntExtra(LISTING, 0);
        guestId = getIntent().getIntExtra(GUEST, 0);
        String draft = state == null ? drafts.getString(draftKey(), "") : state.getString("draft", "");
        messageId = state == null ? drafts.getString(draftKey() + "_retry", null) : state.getString("messageId");
        failedText = messageId == null ? null : draft.trim();
        render(draft, failedText == null ? "" : "Không lưu được tin nhắn.");
    }

    private String draftKey() {
        return listingId > 0 ? "host_" + listingId + "_" + guestId : "thread_" + bookingId;
    }

    private void render(String draft, String error) {
        screen = new SpecScreen(this, listingId > 0 ? "Tin nhắn" : SUPPORT, this::finish);
        beforeRowId = Long.MAX_VALUE;
        history = null;
        setContentView(screen.root);
        SpecScreen current = screen;
        screen.paragraph("Đang tải…");
        // Luồng 0 là hỗ trợ chung; luồng khác phải là đơn của mình (server kiểm tra)
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                if (listingId > 0) return new Object[]{true, db.getHostThread(listingId, guestId)};
                if (bookingId == 0) return new Object[]{true, null};
                Booking booking = db.getOwnedBooking(userId, bookingId);
                return new Object[]{booking != null, booking};
            }
        }, found -> {
            if (screen != current) return;
            thread = listingId > 0 ? (HostThread) found[1] : null;
            screen = new SpecScreen(this, thread == null ? SUPPORT : thread.asHost ? thread.otherName : "Liên hệ với chỗ ở", this::finish);
            beforeRowId = Long.MAX_VALUE;
            setContentView(screen.root);
            if (!(Boolean) found[0]) {
                screen.heading("Không có cuộc trò chuyện");
                composer = null;
                return;
            }
            if (thread != null) {
                hostHeader();
            } else {
                Booking booking = (Booking) found[1];
                if (booking != null) screen.card("Đơn " + Booking.displayId(booking.id), booking.listingName);
            }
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

    // Thẻ chỗ ở đang được hỏi; khách đã ở xong thì có lối vào đánh giá
    private void hostHeader() {
        LinearLayout card = screen.card(thread.listingName, thread.asHost
                ? "Bạn đang nhắn với khách " + thread.otherName + "."
                : "Bạn đang nhắn tin với chỗ ở này.");
        card.addView(screen.button(!thread.asHost && thread.canReview ? "Xem chỗ ở và đánh giá" : "Xem chỗ ở",
                () -> startActivity(new Intent(this, DetailActivity.class)
                        .putExtra(Constants.EXTRA_LISTING_ID, thread.listingId)
                        .putExtra(Constants.EXTRA_CHECK_IN, DateUtil.addDays(1))
                        .putExtra(Constants.EXTRA_CHECK_OUT, DateUtil.addDays(2))
                        .putExtra(Constants.EXTRA_GUESTS, 1)), false));
    }

    private void buildChat(String draft, String error) {
        older = screen.button("Tải tin nhắn cũ hơn", () -> loadHistory(false), false);
        screen.body.addView(older, -1, -2);
        if (thread == null) {
            bubble(screen.body, "Chào bạn! Mình là trợ lý của app. "
                    + "(Đang phát triển: hiện chỉ trả lời vài câu hỏi thường gặp.)", "", true);
        }
        history = screen.column();
        screen.body.addView(history, -1, -2);
        status = screen.text(error, 13, getColor(R.color.tv_danger), false);
        status.setVisibility(error.isEmpty() ? View.GONE : View.VISIBLE);
        screen.body.addView(status);

        screen.showFooter();
        // Câu hỏi gợi ý: bấm là gửi luôn
        android.widget.HorizontalScrollView chips = new android.widget.HorizontalScrollView(this);
        chips.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        String[] suggestions = thread == null
                ? new String[]{"Cách huỷ đơn?", "Thanh toán thế nào?", "Giờ nhận phòng?"}
                : thread.asHost
                ? new String[]{"Chỗ ở vẫn còn trống bạn nhé.", "Giờ nhận phòng là 14:00.", "Cảm ơn bạn đã ở!"}
                : new String[]{"Ngày này còn phòng không?", "Mấy giờ nhận phòng?", "Có chỗ để xe không?"};
        for (String question : suggestions) {
            MaterialButton chip = screen.button(question, () -> {
                composer.setText(question);
                composer.setSelection(composer.length());
                if (thread == null) send();   // với người thật: để sửa lại rồi mới gửi
            }, false);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
            chipParams.setMarginEnd(screen.dp(8));
            row.addView(chip, chipParams);
        }
        chips.addView(row);
        screen.footer.addView(chips, -1, -2);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.BOTTOM);
        composer = new EditText(this);
        composer.setHint("Nhập tin nhắn…");
        composer.setTextSize(15);
        composer.setMaxLines(4);
        composer.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)});
        composer.setText(draft);
        composer.setMinHeight(screen.dp(48));
        composer.setBackground(screen.shape(0xfff2f5f6, 0, 24));
        composer.setPadding(screen.dp(18), screen.dp(10), screen.dp(18), screen.dp(10));
        bar.addView(composer, new LinearLayout.LayoutParams(0, -2, 1));
        send = screen.button(error.isEmpty() ? "Gửi" : "Gửi lại", this::send, true);
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(-2, -2);
        sendParams.setMarginStart(screen.dp(8));
        bar.addView(send, sendParams);
        screen.footer.addView(bar, -1, -2);
        if (thread != null && !thread.canSend) {
            composer.setEnabled(false);
            composer.setHint("Tài khoản bên kia đang bị khoá");
            chips.setVisibility(View.GONE);
        }
        TextWatch.on(composer, this::validate);
        validate();
        loadHistory(true);
    }

    private void validate() {
        send.setEnabled(!sending && !composer.getText().toString().trim().isEmpty());
    }

    // Bong bóng chat: tin của mình bên phải (nền xanh), của hỗ trợ bên trái (nền xám)
    private void bubble(LinearLayout parent, String text, String time, boolean fromSupport) {
        LinearLayout column = screen.column();
        column.setGravity(fromSupport ? Gravity.START : Gravity.END);
        TextView message = screen.text(text, 15, fromSupport ? SpecScreen.INK : 0xffffffff, false);
        message.setBackground(screen.shape(fromSupport ? 0xfff0f3f4 : SpecScreen.TEAL, 0, 18));
        message.setPadding(screen.dp(14), screen.dp(10), screen.dp(14), screen.dp(10));
        message.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.75f));
        message.setContentDescription((fromSupport ? SUPPORT : "Bạn") + ": " + text);
        column.addView(message, -2, -2);
        if (!time.isEmpty()) {
            TextView stamp = screen.text(time, 11, SpecScreen.MUTED, false);
            stamp.setPadding(screen.dp(6), screen.dp(2), screen.dp(6), 0);
            column.addView(stamp, -2, -2);
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(8), 0, 0);
        parent.addView(column, params);
    }

    private void loadHistory(boolean latest) {
        long before = beforeRowId;
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return listingId > 0 ? db.getHostMessages(listingId, guestId, before, PAGE_SIZE + 1)
                        : db.getDemoMessages(userId, bookingId, before, PAGE_SIZE + 1);
            }
        }, messages -> showHistory(messages, latest), error -> older.setText("Không có lịch sử · Thử lại"));
    }

    private void showHistory(ArrayList<DemoMessage> messages, boolean latest) {
        boolean more = messages.size() > PAGE_SIZE;
        if (more) messages.remove(messages.size() - 1);
        if (latest) newestRowId = messages.isEmpty() ? 0 : messages.get(0).rowId;
        if (!messages.isEmpty()) beforeRowId = messages.get(messages.size() - 1).rowId;
        Collections.reverse(messages);
        int contentBefore = screen.body.getHeight();
        int scrollBefore = screen.scroll.getScrollY();
        LinearLayout page = screen.column();
        history.addView(page, 0);
        for (DemoMessage message : messages) {
            String time = message.time;
            if (time.length() >= 16) {
                time = time.substring(11, 16) + " · " + time.substring(8, 10) + "/" + time.substring(5, 7);
            }
            bubble(page, message.text, time, message.fromSupport);
        }
        older.setText("Tải tin nhắn cũ hơn");
        older.setVisibility(more ? View.VISIBLE : View.GONE);
        if (listingId == 0 && bookingId == 0) getSharedPreferences("support_read_" + userId, MODE_PRIVATE)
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
        if (text.isEmpty() || sending) return;
        if (!text.equals(failedText)) {
            messageId = UUID.randomUUID().toString();
            failedText = text;
        }
        saveDraft(text);
        String id = messageId;
        sending = true;
        validate();
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return listingId > 0 ? db.sendHostMessage(listingId, guestId, id, text)
                        : db.saveDemoMessage(userId, bookingId, id, text);
            }
        }, saved -> {
            sending = false;
            failedText = null;
            messageId = null;
            composer.setText("");
            saveDraft("");
            status.setVisibility(View.GONE);
            send.setText("Gửi");
            reloadLatest();
        }, error -> {
            // Giữ nguyên messageId và bản nháp để gửi lại không bị trùng tin
            sending = false;
            if (error.status == 401) {
                Net.defaultFail(this, error);
                return;
            }
            status.setText("Không lưu được tin nhắn.");
            status.setVisibility(View.VISIBLE);
            send.setText("Gửi lại");
            validate();
        });
    }

    private void reloadLatest() {
        history.removeAllViews();
        beforeRowId = Long.MAX_VALUE;
        loadHistory(true);
    }

    private void checkNew() {
        Net.run(this, () -> {
            try (ApiClient db = new ApiClient(this)) {
                return db.getHostMessages(listingId, guestId, Long.MAX_VALUE, 1);
            }
        }, latest -> {
            if (history != null && !latest.isEmpty() && latest.get(0).rowId > newestRowId) {
                newestRowId = latest.get(0).rowId;
                reloadLatest();
            }
        }, error -> { });   // mất mạng thì lần sau hỏi lại
    }

    @Override protected void onResume() {
        super.onResume();
        if (listingId > 0) ui.postDelayed(poll, POLL_MS);
    }

    private void saveDraft(String draft) {
        SharedPreferences.Editor editor = drafts(this, userId).edit().putString(draftKey(), draft);
        editor.putString(draftKey() + "_retry", draft.trim().equals(failedText) ? messageId : null).apply();
    }

    @Override protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poll);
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
