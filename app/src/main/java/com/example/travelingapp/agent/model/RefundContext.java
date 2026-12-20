package com.example.travelingapp.agent.model;

/**
 * Mutable workflow context passed cleanly across the Refund Workflow nodes
 * (Converge RefundFacts -> ApplyRefundRules -> HumanReview -> DraftReply).
 */
public final class RefundContext {
    public final int userId;
    public final String userPrompt;
    public final Integer requestedBookingId;
    public final boolean exceptionRequested;

    public RefundFacts facts;
    public RefundDecision decision;
    public ActionCard actionCard;
    public String reviewGuidance;
    public String replyText;
    public boolean offlineFallbackUsed;

    public RefundContext(int userId, String userPrompt, Integer requestedBookingId, boolean exceptionRequested) {
        this.userId = userId;
        this.userPrompt = userPrompt != null ? userPrompt : "";
        this.requestedBookingId = requestedBookingId;
        this.exceptionRequested = exceptionRequested;
    }
}
