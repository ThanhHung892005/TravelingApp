package com.example.travelingapp.util;

import com.example.travelingapp.R;

public enum PaymentMethod {
    BANK("qr-demo", R.string.payment_bank, R.drawable.ic_payment_bank),
    MOMO("momo-demo", R.string.payment_momo, R.drawable.ic_payment_momo),
    VNPAY("vnpay", R.string.payment_vnpay, R.drawable.ic_payment_vnpay);

    public final String id;
    public final int label;
    public final int icon;

    PaymentMethod(String id, int label, int icon) {
        this.id = id;
        this.label = label;
        this.icon = icon;
    }

    public static PaymentMethod fromId(String id) {
        for (PaymentMethod method : values()) {
            if (method.id.equals(id)) return method;
        }
        return null;
    }
}
