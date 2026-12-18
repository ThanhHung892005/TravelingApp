package com.example.travelingapp.agent.graph;

import com.example.travelingapp.agent.model.RefundFacts;

import java.util.List;

/**
 * Pure-Java Logical Graph Layer interface for read-only Refund & Session fact queries.
 * Enables pure-JVM unit tests via FakeRefundGraphRepository without Android SQLite.
 */
public interface RefundGraphRepository {

    /**
     * Loads User -> Booking -> Listing and CANCELLED history in a single read-only pass
     * strictly scoped to userId (never exposing User.password or User.salt).
     */
    RefundFacts loadRefundFacts(int userId, Integer targetBookingId);

    /**
     * Read-only helper for offline deterministic preference derivation from Favorite/Booking history.
     * Returns compact category/location tags (e.g., "Beach", "Da Nang").
     */
    List<String> loadFavoriteAndBookedCategories(int userId);
}
