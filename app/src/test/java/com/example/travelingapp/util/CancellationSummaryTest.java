package com.example.travelingapp.util;

import com.example.travelingapp.model.Listing;

import org.junit.Test;

import java.time.Instant;

import static org.junit.Assert.*;

public class CancellationSummaryTest {
    private String summary(String now) {
        Listing stay = new Listing();
        stay.policyVersion = CancellationPolicy.VERSION;
        stay.policyZone = "Asia/Ho_Chi_Minh";
        return CancellationPolicy.forStay(stay).summary("2026-12-11", Instant.parse(now));
    }

    @Test public void onlyRemainingTiersAreShown() {
        assertTrue(summary("2026-12-01T00:00:00Z").startsWith("Hoàn 100% nếu huỷ trước ngày 09/12/2026"));
        assertTrue(summary("2026-12-10T05:00:00Z").contains("Hoàn 50% nếu huỷ trước ngày 11/12/2026"));
        assertFalse(summary("2026-12-10T05:00:00Z").contains("09/12/2026"));
        assertTrue(summary("2026-12-11T05:00:00Z").contains("không được hoàn"));
    }
}
