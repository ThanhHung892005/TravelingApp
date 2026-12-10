package com.example.travelingapp.util;

import java.util.Locale;

public final class ProfileFields {
    private ProfileFields() {}

    public static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    public static boolean validName(String value) {
        String name = normalize(value);
        int count = name.codePointCount(0, name.length());
        return count >= 2 && count <= 80;
    }

    public static String initials(String value) {
        String name = normalize(value);
        if (name.isEmpty()) return "?";
        String[] words = name.split("\\s+");
        String first = new String(Character.toChars(words[0].codePointAt(0)));
        String last = words.length == 1 ? "" : new String(Character.toChars(words[words.length - 1].codePointAt(0)));
        return (first + last).toUpperCase(Locale.ROOT);
    }

    // Số điện thoại liên hệ: để trống được, nếu nhập thì 10 chữ số bắt đầu bằng 0 (giống server)
    public static boolean validPhone(String value) {
        String phone = normalize(value);
        return phone.isEmpty() || phone.matches("0[0-9]{9}");
    }
}
