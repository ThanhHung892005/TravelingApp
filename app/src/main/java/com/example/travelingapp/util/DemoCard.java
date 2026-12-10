package com.example.travelingapp.util;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Fixed, masked fixtures for the local checkout. */
public enum DemoCard {
    VISA("visa-demo", "4242", YearMonth.of(2029, 8), false),
    DECLINED("declined-demo", "0002", YearMonth.of(2029, 8), true),
    EXPIRED("expired-demo", "1111", YearMonth.of(2024, 8), false),
    // Chuyển khoản QR mô phỏng: không phải thẻ, không có hạn dùng
    QR("qr-demo", "", YearMonth.of(9999, 12), false);

    public final String id;
    public final String last4;
    public final boolean declines;
    private final YearMonth expiry;

    DemoCard(String id, String last4, YearMonth expiry, boolean declines) {
        this.id = id;
        this.last4 = last4;
        this.expiry = expiry;
        this.declines = declines;
    }

    public static DemoCard fromId(String id) {
        for (DemoCard card : values()) if (card.id.equals(id)) return card;
        return null;
    }

    public boolean expired() {
        return expired(YearMonth.now());
    }

    boolean expired(YearMonth now) {
        return expiry.isBefore(now);
    }

    public String expiresText() {
        return expiry.format(DateTimeFormatter.ofPattern("MM/uu", Locale.ROOT));
    }

    public String label() {
        return this == QR ? "Chuyển khoản QR (demo)" : "Visa •••• " + last4 + " (demo)";
    }
}
