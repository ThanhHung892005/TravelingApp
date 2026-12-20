package com.example.travelingapp.activity;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.R;
import com.example.travelingapp.agent.AgentConversationStore;
import com.example.travelingapp.agent.model.ActionCard;
import com.example.travelingapp.agent.model.AgentReply;
import com.example.travelingapp.net.ApiClient;
import com.example.travelingapp.net.ApiException;
import com.example.travelingapp.net.Net;
import com.example.travelingapp.util.Constants;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.MarkdownLite;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.util.TextWatch;
import com.example.travelingapp.view.SpecScreen;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;

// Chat với trợ lý du lịch AI (server: POST /agent/chat). Trợ lý chỉ ĐỌC dữ liệu (tìm chỗ ở, báo giá, xem đơn,
// tra chính sách); đặt hay huỷ phòng người dùng tự bấm thẻ để sang màn có sẵn rồi xác nhận.
public class AgentChatActivity extends AppCompatActivity {
    private static final String EXTRA_CONVERSATION = "conversation";
    private static final int MAX_HISTORY = 10;    // số tin gần nhất gửi kèm để trợ lý hiểu ngữ cảnh

    // Một tin trong cuộc trò chuyện
    private static class Msg {
        boolean user;
        boolean error;                  // tin báo lỗi: không gửi lại làm ngữ cảnh
        String text = "";
        String retry = "";              // câu hỏi để bấm "Thử lại"
        final ArrayList<ActionCard> cards = new ArrayList<>();
        final ArrayList<AgentReply.Shortcut> shortcuts = new ArrayList<>();
    }

    // actionType của gợi ý do app tự thêm: bấm là hỏi luôn câu trên nút
    private static final String ASK = "ASK";

    private final ArrayList<Msg> messages = new ArrayList<>();
    private SpecScreen screen;
    private LinearLayout chat;
    private TextView typing;
    private EditText composer;
    private ImageButton send;
    private boolean sending;
    private int userId;
    private String conversationId;
    private AgentConversationStore store;

    public static Intent open(Context context, String conversationId) {
        return new Intent(context, AgentChatActivity.class).putExtra(EXTRA_CONVERSATION, conversationId);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        conversationId = getIntent().getStringExtra(EXTRA_CONVERSATION);
        if (userId <= 0 || conversationId == null) {
            finish();
            return;
        }
        store = new AgentConversationStore(this, userId);

        screen = new SpecScreen(this, getString(R.string.assistant_title), this::finish);
        setContentView(screen.root);
        chat = screen.column();
        screen.body.addView(chat, -1, -2);
        typing = screen.text("Trợ lý đang trả lời…", 13, SpecScreen.MUTED, false);
        typing.setPadding(screen.dp(6), screen.dp(8), 0, 0);
        typing.setVisibility(View.GONE);
        screen.body.addView(typing);

        screen.showFooter();
        screen.footer.setPadding(screen.dp(14), screen.dp(6), screen.dp(14), screen.dp(10));
        View bar = getLayoutInflater().inflate(R.layout.agent_chat_composer, screen.footer, false);
        screen.footer.addView(bar);
        composer = bar.findViewById(R.id.agentChatDraft);
        composer.setOnFocusChangeListener((view, focused) -> bar.setActivated(focused));
        bar.findViewById(R.id.agentChatHistory).setOnClickListener(view -> finish());
        send = bar.findViewById(R.id.agentChatSend);
        send.setOnClickListener(view -> ask(composer.getText().toString(), true));
        TextWatch.on(composer, this::validate);
    }

    private final SharedPreferences.OnSharedPreferenceChangeListener conversationListener = (prefs, key) -> {
        if (AgentConversationStore.key(conversationId).equals(key)) reloadConversation();
    };

    @Override protected void onStart() {
        super.onStart();
        if (store == null || !currentAccount(this)) {
            finish();
            return;
        }
        store.observe(conversationListener);
        reloadConversation();
    }

    @Override protected void onStop() {
        if (store != null) store.stopObserving(conversationListener);
        super.onStop();
    }

    private boolean currentAccount(Context context) {
        return userId > 0 && new SessionManager(context).getUserId() == userId;
    }

    private void reloadConversation() {
        if (!currentAccount(this)) return;
        messages.clear();
        loadSaved();
        if (messages.isEmpty()) addWelcome();
        setSending(store.isPending(conversationId));
        Msg last = messages.get(messages.size() - 1);
        if (last.user && !sending) {
            addError("Chưa nhận được câu trả lời.", last.text);
        }
        render();
    }

    private void validate() {
        send.setEnabled(!sending && !composer.getText().toString().trim().isEmpty());
    }

    private void setSending(boolean value) {
        sending = value;
        typing.setVisibility(value ? View.VISIBLE : View.GONE);
        validate();
        if (value) scrollDown();
    }

    // ===================== GỬI / NHẬN =====================
    // addUser = false: bấm "Thử lại" thì không thêm lại bong bóng của người dùng
    private void ask(String raw, boolean addUser) {
        String text = raw.trim();
        if (text.isEmpty() || !currentAccount(this) || !store.beginRequest(conversationId)) return;
        // Ngữ cảnh gửi kèm: các tin TRƯỚC câu hỏi này
        JSONArray history = buildHistory(addUser ? null : text);
        if (addUser) {
            Msg m = new Msg();
            m.user = true;
            m.text = text;
            messages.add(m);
            composer.setText("");
        }
        setSending(true);
        save();
        Context app = getApplicationContext();
        Net.run(() -> {
            if (!currentAccount(app)) throw new ApiException(401, "Phiên đăng nhập đã thay đổi.");
            try (ApiClient db = new ApiClient(app)) {
                return db.agentChat(text, history);
            }
        }, reply -> {
            store.endRequest(conversationId);
            Msg m = new Msg();
            m.text = reply.text;
            m.error = reply.isError();
            m.retry = reply.isError() ? (reply.retryPrompt.isEmpty() ? text : reply.retryPrompt) : "";
            m.cards.addAll(reply.cards);
            m.shortcuts.addAll(reply.shortcuts);
            messages.add(m);
            save();
        }, error -> {
            store.endRequest(conversationId);
            addError(error.getMessage(), text);
            save();
            if (error.status == 401 && !isFinishing() && !isDestroyed() && currentAccount(this)) {
                Net.defaultFail(this, error);
            }
        });
    }

    private void addError(String message, String retry) {
        Msg m = new Msg();
        m.error = true;
        m.text = message;
        m.retry = retry;
        messages.add(m);
    }

    // Lấy tối đa MAX_HISTORY tin gần nhất (bỏ tin lỗi, bỏ tin chào). skipLast: bỏ tin người dùng cuối nếu trùng chữ
    private JSONArray buildHistory(String skipLast) {
        ArrayList<Msg> source = new ArrayList<>(messages);
        if (skipLast != null && !source.isEmpty()) {
            Msg last = source.get(source.size() - 1);
            if (last.user && last.text.equals(skipLast)) source.remove(source.size() - 1);
        }
        ArrayList<Msg> picked = new ArrayList<>();
        for (int i = source.size() - 1; i >= 0 && picked.size() < MAX_HISTORY; i--) {
            Msg m = source.get(i);
            if (!m.error && !m.text.isEmpty() && (m.user || i > 0)) picked.add(0, m);
        }
        JSONArray out = new JSONArray();
        try {
            for (Msg m : picked) {
                String text = m.text.length() > 2000 ? m.text.substring(0, 2000) : m.text;   // server nhận tối đa 2000
                out.put(new JSONObject().put("sender", m.user ? "USER" : "ASSISTANT").put("text", text));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    // ===================== HIỂN THỊ =====================
    private void render() {
        chat.removeAllViews();
        for (int i = 0; i < messages.size(); i++) {
            Msg m = messages.get(i);
            bubble(m);
            for (ActionCard card : m.cards) addCard(card);
            boolean last = i == messages.size() - 1;
            if (last && !m.user && !sending) addActions(m);   // gợi ý và "Thử lại" chỉ ở tin cuối
        }
        scrollDown();
    }

    private void scrollDown() {
        screen.scroll.post(() -> screen.scroll.scrollTo(0, screen.body.getHeight()));
    }

    // Tin của mình bên phải (xanh), của trợ lý bên trái (xám, lỗi thì nền đỏ nhạt)
    private void bubble(Msg m) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(m.user ? Gravity.END : Gravity.START);
        if (!m.user) {
            ImageView avatar = new ImageView(this);
            avatar.setImageResource(R.drawable.ic_robot);
            avatar.setColorFilter(SpecScreen.TEAL);
            avatar.setBackground(screen.shape(SpecScreen.PALE, 0, 16));
            avatar.setPadding(screen.dp(5), screen.dp(5), screen.dp(5), screen.dp(5));
            avatar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams iconSize = new LinearLayout.LayoutParams(screen.dp(32), screen.dp(32));
            iconSize.setMarginEnd(screen.dp(8));
            row.addView(avatar, iconSize);
        }
        TextView text = screen.text(m.text, 15, m.user ? 0xffffffff : SpecScreen.INK, false);
        text.setBackground(screen.shape(m.user ? SpecScreen.TEAL : m.error ? 0xfffdecea : 0xfff0f3f4, 0, 18));
        text.setPadding(screen.dp(14), screen.dp(10), screen.dp(14), screen.dp(10));
        text.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.75f));
        if (!m.user) text.setText(MarkdownLite.toSpannable(m.text));   // trợ lý hay trả markdown
        text.setTextIsSelectable(true);
        text.setContentDescription((m.user ? "Bạn: " : "Trợ lý: ") + MarkdownLite.toPlain(m.text));
        row.addView(text, -2, -2);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(10), 0, 0);
        chat.addView(row, params);
    }

    // Thẻ hành động: bấm để sang màn có sẵn (xem chỗ ở, xác nhận đặt, đơn của tôi…)
    private void addCard(ActionCard card) {
        LinearLayout box = screen.column();
        LinearLayout view = screen.card(box, card.title, card.subtitle.isEmpty() ? null : card.subtitle);
        if (!card.badgeText.isEmpty()) {
            TextView badge = screen.text(card.badgeText, 14, SpecScreen.TEAL, true);
            badge.setPadding(0, screen.dp(6), 0, 0);
            view.addView(badge);
        }
        TextView open = screen.text(cardAction(card), 13, SpecScreen.TEAL, true);
        open.setPadding(0, screen.dp(6), 0, 0);
        view.addView(open);
        view.setOnClickListener(v -> openCard(card));
        view.setContentDescription(card.title + ". " + card.subtitle + ". " + cardAction(card));
        chat.addView(box, -1, -2);
    }

    private static String cardAction(ActionCard card) {
        switch (card.type) {
            case OPEN_CONFIRM: return "Tiếp tục đặt phòng ›";
            case OPEN_DETAIL: return "Xem chỗ ở ›";
            case OPEN_BOOKINGS: return card.bookingId > 0 ? "Xem đơn ›" : "Mở Đặt chỗ ›";
            default: return "Xem điều khoản ›";
        }
    }

    // Nút gợi ý nhanh và nút "Thử lại" dưới tin cuối của trợ lý
    private void addActions(Msg m) {
        if (m.retry.isEmpty() && m.shortcuts.isEmpty()) return;
        if (messages.size() == 1 && m.retry.isEmpty()) {
            for (AgentReply.Shortcut shortcut : m.shortcuts) {
                chat.addView(screen.button(shortcut.label, () -> onShortcut(shortcut), false), -1, -2);
            }
            return;
        }
        HorizontalScrollView scroll = new HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        if (!m.retry.isEmpty()) addChip(row, "Thử lại", () -> {
            messages.remove(messages.size() - 1);   // bỏ tin lỗi rồi hỏi lại câu trước đó
            ask(m.retry, false);
        });
        for (AgentReply.Shortcut s : m.shortcuts) addChip(row, s.label, () -> onShortcut(s));
        scroll.addView(row);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, screen.dp(8), 0, 0);
        chat.addView(scroll, params);
    }

    private void addChip(LinearLayout row, String label, Runnable action) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(screen.dp(8));
        row.addView(screen.button(label, action, false), params);
    }

    private void onShortcut(AgentReply.Shortcut s) {
        switch (s.actionType) {
            case "OPEN_MY_BOOKINGS":
                startActivity(new Intent(this, MainActivity.class).putExtra(Constants.EXTRA_OPEN_TAB, 2));
                break;
            default:   // ASK, BROWSE_BEACH, BROWSE_MOUNTAIN, BROWSE_CAMPING: hỏi trợ lý bằng chữ trên nút
                ask(s.label, true);
        }
    }

    // ===================== MỞ MÀN KHÁC =====================
    private void openCard(ActionCard c) {
        switch (c.type) {
            case OPEN_DETAIL: {
                // Màn Chi tiết cần ngày + số khách: lấy từ thẻ, thiếu thì mặc định ngày mai -> ngày kia, 1 khách
                boolean hasDates = c.checkIn != null && c.checkIn.length() >= 10 && c.checkOut != null && c.checkOut.length() >= 10;
                Intent i = new Intent(this, DetailActivity.class)
                        .putExtra(Constants.EXTRA_LISTING_ID, c.listingId)
                        .putExtra(Constants.EXTRA_CHECK_IN, hasDates ? c.checkIn : DateUtil.addDays(1))
                        .putExtra(Constants.EXTRA_CHECK_OUT, hasDates ? c.checkOut : DateUtil.addDays(2))
                        .putExtra(Constants.EXTRA_GUESTS, Math.max(1, c.guests))
                        .putExtra(Constants.EXTRA_CHILDREN, c.children);
                startActivity(i);
                break;
            }
            case OPEN_CONFIRM: {
                // Màn xác nhận tự giữ chỗ và kiểm tra lại với server; người dùng tự bấm thanh toán
                Intent i = new Intent(this, ConfirmActivity.class)
                        .putExtra(Constants.EXTRA_LISTING_ID, c.listingId)
                        .putExtra(Constants.EXTRA_CHECK_IN, c.checkIn)
                        .putExtra(Constants.EXTRA_CHECK_OUT, c.checkOut)
                        .putExtra(Constants.EXTRA_GUESTS, Math.max(1, c.guests))
                        .putExtra(Constants.EXTRA_CHILDREN, c.children);
                startActivity(i);
                break;
            }
            case OPEN_BOOKINGS:
                if (c.bookingId > 0) {
                    startActivity(BookingDetailsActivity.open(this, c.bookingId));
                } else {
                    startActivity(new Intent(this, MainActivity.class).putExtra(Constants.EXTRA_OPEN_TAB, 2));
                }
                break;
            default:   // OPEN_POLICY: tải nguyên văn điều khoản từ server (GET /agent/policies/{clauseId})
                openPolicyDialog(c);
        }
    }

    private void openPolicyDialog(ActionCard c) {
        String cid = c.clauseId != null && !c.clauseId.trim().isEmpty() ? c.clauseId.trim() : c.subtitle.trim();
        if (cid.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setTitle(c.title)
                    .setMessage("Không tìm thấy mã điều khoản để tra cứu.")
                    .setPositiveButton("Đóng", null)
                    .show();
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(c.title)
                .setMessage("Đang tải nội dung điều khoản " + cid + "…")
                .setPositiveButton("Đóng", null)
                .show();
        Context app = getApplicationContext();
        Net.run(() -> {
            try (ApiClient api = new ApiClient(app)) {
                return api.getPolicyClause(cid);
            }
        }, res -> {
            if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
            String title = res.optString("title", c.title);
            String version = res.optString("version", "");
            String scope = "LISTING".equals(res.optString("scope")) ? "Quy định riêng của chỗ ở" : "Quy định chung";
            String exact = res.optString("exactText", "");
            String header = cid + (version.isEmpty() ? "" : " · " + version) + " · " + scope;
            dialog.setTitle(title);
            dialog.setMessage(header + "\n\n" + (exact.isEmpty() ? "Chưa có nội dung chi tiết." : exact));
        }, err -> {
            if (isFinishing() || isDestroyed() || !dialog.isShowing()) return;
            dialog.setMessage("Không tải được nội dung điều khoản " + cid + ": " + err.getMessage());
        });
    }

    private void addWelcome() {
        Msg m = new Msg();
        m.text = "Bạn muốn đi đâu? Hãy cho mình biết địa điểm, ngày đi và số khách để tìm chỗ phù hợp.";
        for (String q : new String[]{"Tìm chỗ ở gần biển", "Xem đơn đặt của tôi", "Hỏi về chính sách huỷ phòng"}) {
            m.shortcuts.add(new AgentReply.Shortcut(q, ASK));
        }
        messages.add(m);
    }

    private void save() {
        JSONArray out = new JSONArray();
        try {
            for (Msg m : messages) {
                JSONObject o = new JSONObject().put("user", m.user).put("error", m.error)
                        .put("text", m.text).put("retry", m.retry);
                JSONArray cards = new JSONArray();
                for (ActionCard c : m.cards) {
                    cards.put(new JSONObject().put("type", c.type.name()).put("title", c.title)
                            .put("subtitle", c.subtitle).put("badge", c.badgeText).put("bookingId", c.bookingId)
                            .put("listingId", c.listingId).put("checkIn", c.checkIn).put("checkOut", c.checkOut)
                            .put("guests", c.guests).put("children", c.children).put("clauseId", c.clauseId));
                }
                JSONArray shortcuts = new JSONArray();
                for (AgentReply.Shortcut s : m.shortcuts) {
                    shortcuts.put(new JSONObject().put("label", s.label).put("actionType", s.actionType));
                }
                out.put(o.put("cards", cards).put("shortcuts", shortcuts));
            }
        } catch (JSONException ignored) {
        }
        store.save(conversationId, out);
    }

    private void loadSaved() {
        AgentConversationStore.Conversation conversation = store.get(conversationId);
        if (conversation == null) return;
        try {
            JSONArray in = conversation.messages;
            for (int i = 0; i < in.length(); i++) {
                JSONObject o = in.getJSONObject(i);
                Msg m = new Msg();
                m.user = o.optBoolean("user");
                m.error = o.optBoolean("error");
                m.text = o.optString("text");
                m.retry = o.optString("retry");
                JSONArray cards = o.optJSONArray("cards");
                for (int k = 0; cards != null && k < cards.length(); k++) {
                    JSONObject c = cards.getJSONObject(k);
                    m.cards.add(new ActionCard(ActionCard.Type.valueOf(c.optString("type")), c.optString("title"),
                            c.optString("subtitle"), c.optString("badge"), c.optInt("bookingId"), c.optInt("listingId"),
                            c.optString("checkIn"), c.optString("checkOut"), c.optInt("guests"), c.optInt("children"),
                            c.optString("clauseId")));
                }
                JSONArray shortcuts = o.optJSONArray("shortcuts");
                for (int k = 0; shortcuts != null && k < shortcuts.length(); k++) {
                    JSONObject s = shortcuts.getJSONObject(k);
                    m.shortcuts.add(new AgentReply.Shortcut(s.optString("label"), s.optString("actionType")));
                }
                messages.add(m);
            }
        } catch (JSONException | IllegalArgumentException e) {
            messages.clear();   // dữ liệu lưu hỏng: bắt đầu lại, không crash
        }
    }
}
