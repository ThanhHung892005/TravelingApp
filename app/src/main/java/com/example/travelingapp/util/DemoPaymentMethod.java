package com.example.travelingapp.util;

import com.example.travelingapp.R;

public enum DemoPaymentMethod {
    BANK("qr-demo", R.string.payment_bank, R.drawable.ic_payment_bank),
    MOMO("momo-demo", R.string.payment_momo, R.drawable.ic_payment_momo);

    public final String id;
    public final int label;
    public final int icon;

    DemoPaymentMethod(String id, int label, int icon) {
        this.id = id;
        this.label = label;
        this.icon = icon;
    }

    public static DemoPaymentMethod fromId(String id) {
        for (DemoPaymentMethod method : values()) {
            if (method.id.equals(id)) return method;
        }
        return null;
    }
}
