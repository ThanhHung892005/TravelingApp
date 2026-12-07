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

    public static String maskedMobile(String value) {
        if (value == null || !value.matches("\\+[1-9][0-9]{7,14}")) return "";
        return "••• ••• " + value.substring(value.length() - 4);
    }
}
