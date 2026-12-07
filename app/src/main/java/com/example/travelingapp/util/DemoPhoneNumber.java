package com.example.travelingapp.util;

public final class DemoPhoneNumber {
    public static final String SAMPLE = "+12025550101";

    private DemoPhoneNumber() {}

    /** The demo offers the +1 country code and accepts national or complete E.164 input. */
    public static String normalize(String value) {
        if (value == null) return null;
        String number = value.replaceAll("[ .()\\-]", "");
        if (!number.startsWith("+")) number = "+1" + number;
        return number.matches("\\+1[2-9][0-9]{2}[2-9][0-9]{6}") ? number : null;
    }
}
