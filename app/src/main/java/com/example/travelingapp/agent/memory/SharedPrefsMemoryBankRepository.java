package com.example.travelingapp.agent.memory;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.travelingapp.agent.model.UserMemoryFact;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local SharedPreferences implementation of MemoryBankRepository.
 * Keeps SQLite DB_VERSION = 9 completely untouched while persisting up to 5-10
 * allowlisted preference facts per userId as compact JSON.
 */
public final class SharedPrefsMemoryBankRepository implements MemoryBankRepository {

    private static final String PREF_NAME = "traveling_agent_memory_bank";
    private static final String KEY_PREFIX = "user_facts_";

    private final SharedPreferences prefs;

    public SharedPrefsMemoryBankRepository(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public synchronized List<UserMemoryFact> getFacts(int userId, int maxFacts) {
        if (userId <= 0 || maxFacts <= 0) {
            return Collections.emptyList();
        }
        String raw = prefs.getString(KEY_PREFIX + userId, "");
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        List<UserMemoryFact> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(raw);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                UserMemoryFact fact = new UserMemoryFact(
                        obj.optString("k", ""),
                        obj.optString("v", ""),
                        obj.optLong("t", 0L)
                );
                if (fact.isValid()) {
                    result.add(fact);
                }
            }
        } catch (Exception ignored) {
            return Collections.emptyList();
        }
        result.sort(Comparator.comparingLong((UserMemoryFact f) -> f.updatedAtMs).reversed());
        if (result.size() > maxFacts) {
            return Collections.unmodifiableList(new ArrayList<>(result.subList(0, maxFacts)));
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public synchronized void upsertFacts(int userId, List<UserMemoryFact> facts, int maxFacts) {
        if (userId <= 0 || facts == null || facts.isEmpty()) {
            return;
        }
        int cap = Math.max(1, Math.min(DEFAULT_MAX_FACTS, maxFacts));
        Map<String, UserMemoryFact> merged = new LinkedHashMap<>();

        for (UserMemoryFact existing : getFacts(userId, DEFAULT_MAX_FACTS)) {
            merged.put(existing.factKey, existing);
        }
        for (UserMemoryFact incoming : facts) {
            if (incoming != null && incoming.isValid()) {
                merged.put(incoming.factKey, incoming);
            }
        }

        List<UserMemoryFact> sorted = new ArrayList<>(merged.values());
        sorted.sort(Comparator.comparingLong((UserMemoryFact f) -> f.updatedAtMs).reversed());
        if (sorted.size() > cap) {
            sorted = new ArrayList<>(sorted.subList(0, cap));
        }

        JSONArray out = new JSONArray();
        for (UserMemoryFact fact : sorted) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("k", fact.factKey);
                obj.put("v", fact.factValue);
                obj.put("t", fact.updatedAtMs);
                out.put(obj);
            } catch (Exception ignored) {
            }
        }
        prefs.edit().putString(KEY_PREFIX + userId, out.toString()).apply();
    }

    @Override
    public synchronized void clearUser(int userId) {
        if (userId <= 0) return;
        prefs.edit().remove(KEY_PREFIX + userId).apply();
    }
}
