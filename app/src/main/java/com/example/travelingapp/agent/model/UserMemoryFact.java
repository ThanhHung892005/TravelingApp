package com.example.travelingapp.agent.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Durable, allowlisted user preference fact stored in Memory Bank.
 * Rejects any sensitive credential or payment keys by design.
 */
public final class UserMemoryFact {

    public static final Set<String> ALLOWED_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "preferred_category",
            "preferred_region",
            "default_guests",
            "max_budget_usd",
            "preferred_amenities",
            "preferred_type",
            "travel_style",
            "preferred_language"
    )));

    private static final String[] FORBIDDEN_SUBSTRINGS = new String[]{
            "password", "salt", "hash", "token", "secret", "card", "cvv", "payment", "ref_code", "bank", "api_key"
    };

    public final String factKey;
    public final String factValue;
    public final long updatedAtMs;

    public UserMemoryFact(String factKey, String factValue, long updatedAtMs) {
        this.factKey = factKey != null ? factKey.trim().toLowerCase(Locale.US) : "";
        this.factValue = factValue != null ? factValue.trim() : "";
        this.updatedAtMs = updatedAtMs;
    }

    public static boolean isAllowedKey(String key) {
        if (key == null) return false;
        String normalized = key.trim().toLowerCase(Locale.US);
        if (!ALLOWED_KEYS.contains(normalized)) return false;
        for (String forbidden : FORBIDDEN_SUBSTRINGS) {
            if (normalized.contains(forbidden)) return false;
        }
        return true;
    }

    public static boolean isSafeValue(String value) {
        if (value == null) return false;
        String trimmed = value.trim();
        if (trimmed.isEmpty() || trimmed.length() > 120) return false;
        String lower = trimmed.toLowerCase(Locale.US);
        for (String forbidden : FORBIDDEN_SUBSTRINGS) {
            if (lower.contains(forbidden)) return false;
        }
        return true;
    }

    public boolean isValid() {
        return isAllowedKey(factKey) && isSafeValue(factValue);
    }
}
