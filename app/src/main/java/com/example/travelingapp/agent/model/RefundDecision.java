package com.example.travelingapp.agent.model;

/**
 * Deterministic rule evaluation outcome emitted by ApplyRefundRulesNode (R1-R8).
 * Always enforces mutated = false (read-only guarantee).
 */
public final class RefundDecision {

    public enum DecisionType {
        DENIED,        // R1: invalid user, locked, or ADMIN
        NO_ORDERS,     // R2: 0 PAID bookings
        DISAMBIGUATE,  // R3: >1 PAID bookings, ask user to choose
        INELIGIBLE,    // R4 / R7: already cancelled, non-PAID, or 0% / IN_PROGRESS
        AUTO_APPROVE,  // R5 (100%) / R6 (50%) clean cases
        NEEDS_REVIEW   // R6-EX: exception request or high cancellation risk
    }

    public final String ruleCode;
    public final DecisionType decisionType;
    public final boolean eligible;
    public final int bookingId;
    public final String listingName;
    public final String checkIn;
    public final int daysBeforeCheckIn;
    public final int refundPercent;
    public final double totalUsd;
    public final double refundUsd;
    public final String reasonCode;
    public final boolean mutated;

    public RefundDecision(
            String ruleCode,
            DecisionType decisionType,
            boolean eligible,
            int bookingId,
            String listingName,
            String checkIn,
            int daysBeforeCheckIn,
            int refundPercent,
            double totalUsd,
            double refundUsd,
            String reasonCode) {
        this.ruleCode = ruleCode != null ? ruleCode : "";
        this.decisionType = decisionType;
        this.eligible = eligible;
        this.bookingId = bookingId;
        this.listingName = listingName != null ? listingName : "";
        this.checkIn = checkIn != null ? checkIn : "";
        this.daysBeforeCheckIn = daysBeforeCheckIn;
        this.refundPercent = refundPercent;
        this.totalUsd = totalUsd;
        this.refundUsd = refundUsd;
        this.reasonCode = reasonCode != null ? reasonCode : "";
        this.mutated = false; // Read-only invariant
    }
}
