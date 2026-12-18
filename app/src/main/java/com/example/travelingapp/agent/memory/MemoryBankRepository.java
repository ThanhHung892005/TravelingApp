package com.example.travelingapp.agent.memory;

import com.example.travelingapp.agent.model.UserMemoryFact;

import java.util.List;

/**
 * Pure-Java repository contract for durable per-user preference facts (Memory Bank).
 * Enforces per-user isolation, allowlist filtering, and bounded fact count (5-10 facts).
 */
public interface MemoryBankRepository {

    int DEFAULT_MAX_FACTS = 10;

    List<UserMemoryFact> getFacts(int userId, int maxFacts);

    void upsertFacts(int userId, List<UserMemoryFact> facts, int maxFacts);

    void clearUser(int userId);
}
