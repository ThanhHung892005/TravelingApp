package com.example.travelingapp.util;

import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;

// Gọi action mỗi khi nội dung ô nhập thay đổi
public final class TextWatch {
    private TextWatch() {}

    public static void on(EditText field, Runnable action) {
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { action.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }
}
