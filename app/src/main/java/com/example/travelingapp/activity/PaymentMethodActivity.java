package com.example.travelingapp.activity;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.CheckBox;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;

import com.example.travelingapp.util.CheckoutQuote;
import com.example.travelingapp.util.DateUtil;
import com.example.travelingapp.util.DemoCard;
import com.example.travelingapp.util.PricingUtil;
import com.example.travelingapp.util.SessionManager;
import com.example.travelingapp.view.SpecScreen;
import com.google.android.material.button.MaterialButton;

import java.util.LinkedHashSet;

public class PaymentMethodActivity extends AppCompatActivity {
    public static final String METHOD = "demo_card_id";
    public static final String SESSION_CARD = "session_demo_card";
    private static final String SAVED = "saved_demo_card";
    private int userId;
    private CheckoutQuote quote;
    private boolean adding;
    private boolean saveConsent;
    private DemoCard selected;
    private DemoCard sessionCard;
    private DemoCard fixture;
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        userId = new SessionManager(this).getUserId();
        if (userId < 1) {
            finish();
            return;
        }
        quote = (CheckoutQuote) getIntent().getSerializableExtra(CheckoutQuote.EXTRA);
        prefs = getSharedPreferences("demo_payment_" + userId, MODE_PRIVATE);
        if (state != null) {
            adding = state.getBoolean("adding");
            saveConsent = state.getBoolean("saveConsent");
            selected = DemoCard.fromId(state.getString("selected"));
            sessionCard = DemoCard.fromId(state.getString("sessionCard"));
            fixture = DemoCard.fromId(state.getString("fixture"));
        } else {
            selected = DemoCard.fromId(getIntent().getStringExtra(METHOD));
            sessionCard = DemoCard.fromId(getIntent().getStringExtra(SESSION_CARD));
            if (sessionCard == null && selected != DemoCard.QR) sessionCard = selected;
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { if (adding) chooseMethod(); else finish(); }
        });
        if (quote == null) {
            SpecScreen screen = new SpecScreen(this, "Phương thức thanh toán", this::finish);
            screen.heading("Không có báo giá thanh toán");
            screen.action("Về trang thanh toán", this::finish, true);
            setContentView(screen.root);
        } else if (adding) addCard();
        else chooseMethod();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!currentAccount()) finish();
    }

    private boolean currentAccount() {
        return userId > 0 && new SessionManager(this).getUserId() == userId;
    }

    private DemoCard savedCard() {
        DemoCard card = DemoCard.fromId(prefs.getString(SAVED, null));
        return card == null && prefs.getBoolean("saveDemoCard", false) ? DemoCard.VISA : card;
    }

    private void chooseMethod() {
        adding = false;
        fixture = null;
        saveConsent = false;
        if (selected != null && selected.expired()) selected = null;
        SpecScreen screen = new SpecScreen(this, "Phương thức thanh toán", this::finish);
        screen.heading("Chọn cách thanh toán");
        screen.paragraph("Thẻ mẫu hoặc chuyển khoản QR, đều là mô phỏng.");
        LinkedHashSet<DemoCard> available = new LinkedHashSet<>();
        DemoCard saved = savedCard();
        if (saved != null) available.add(saved);
        if (sessionCard != null) available.add(sessionCard);
        boolean noCard = available.isEmpty();
        available.add(DemoCard.QR);   // chuyển khoản QR luôn chọn được

        MaterialButton confirm = screen.action("Dùng phương thức này", () -> {
            if (!currentAccount() || selected == null || selected.expired()) return;
            setResult(RESULT_OK, new Intent().putExtra(METHOD, selected.id).putExtra(CheckoutQuote.EXTRA, quote));
            finish();
        }, true);
        confirm.setEnabled(selected != null);
        RadioGroup choices = new RadioGroup(this);
        for (DemoCard card : available) {
            RadioButton row = cardRow(screen, card);
            row.setEnabled(!card.expired());
            choices.addView(row);
            row.setOnClickListener(view -> {
                selected = card;
                confirm.setEnabled(true);
            });
            if (selected == card) choices.check(row.getId());
        }
        screen.card("Phương thức thanh toán", null).addView(choices);
        if (noCard) screen.paragraph("Chưa có thẻ. Bạn có thể thêm thẻ demo.");
        screen.body.addView(screen.button("Thêm thẻ mới", this::addCard, false));
        screen.card("Tóm tắt thanh toán", PricingUtil.money(quote.nightlyRate) + " × " + quote.nights
                + " đêm" + " · " + PricingUtil.money(quote.roomTotal)
                + "\nPhí dịch vụ (" + com.example.travelingapp.util.Constants.FEE_PERCENT + "%) · " + PricingUtil.money(quote.fee)
                + "\nThuế demo · " + PricingUtil.money(0)
                + "\nThanh toán toàn bộ · " + PricingUtil.money(quote.total));
        screen.paragraph(DateUtil.stayDates(quote.checkIn, quote.checkOut) + " · " + quote.guests + " khách");
        setContentView(screen.root);
    }

    private void addCard() {
        adding = true;
        SpecScreen screen = new SpecScreen(this, "Thêm thẻ thanh toán", this::chooseMethod);
        screen.heading("Thêm thẻ");
        screen.paragraph("Chọn một thẻ mẫu đã che số. Bản demo không thu số thẻ hay mã bảo mật.");
        RadioGroup choices = new RadioGroup(this);
        TextView feedback = screen.text("", 14, SpecScreen.INK, false);
        feedback.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        CheckBox save = new CheckBox(this);
        save.setText("Lưu thẻ demo cho chuyến sau");
        save.setMinHeight(screen.dp(48));
        save.setChecked(saveConsent);
        save.setOnCheckedChangeListener((button, checked) -> saveConsent = checked);
        MaterialButton add = screen.action("Thêm thẻ demo", () -> {
            if (fixture == null || fixture.expired() || !currentAccount()) return;
            if (saveConsent && !prefs.edit().putString(SAVED, fixture.id).remove("saveDemoCard").commit()) {
                feedback.setText("Không lưu được thẻ. Thử lại hoặc bỏ chọn Lưu.");
                return;
            }
            sessionCard = fixture;
            selected = fixture;
            chooseMethod();
        }, true);
        Runnable refresh = () -> {
            boolean usable = fixture != null && !fixture.expired();
            add.setEnabled(usable);
            save.setEnabled(usable);
            if (!usable) save.setChecked(false);
            feedback.setText(fixture != null && fixture.expired() ? "Thẻ mẫu này đã hết hạn." : "");
        };
        for (DemoCard card : DemoCard.values()) {
            if (card == DemoCard.QR) continue;   // màn này chỉ thêm thẻ
            RadioButton row = cardRow(screen, card);
            choices.addView(row);
            row.setOnClickListener(view -> {
                fixture = card;
                refresh.run();
            });
            if (fixture == card) choices.check(row.getId());
        }
        screen.card("Thẻ mẫu", null).addView(choices);
        screen.body.addView(save);
        screen.body.addView(feedback);
        refresh.run();
        setContentView(screen.root);
    }

    private RadioButton cardRow(SpecScreen screen, DemoCard card) {
        RadioButton row = new RadioButton(this);
        row.setId(android.view.View.generateViewId());
        row.setMinHeight(screen.dp(52));
        String state = card.expired() ? " · Hết hạn" : card.declines ? " · Thẻ thử bị từ chối" : "";
        row.setText(card == DemoCard.QR ? card.label() + "\nQuét mã, không dùng thẻ"
                : card.label() + "\nHạn dùng " + card.expiresText() + state);
        return row;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("adding", adding);
        state.putBoolean("saveConsent", saveConsent);
        state.putString("selected", selected == null ? null : selected.id);
        state.putString("sessionCard", sessionCard == null ? null : sessionCard.id);
        state.putString("fixture", fixture == null ? null : fixture.id);
        super.onSaveInstanceState(state);
    }
}
