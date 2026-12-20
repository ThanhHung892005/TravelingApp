package com.example.travelingapp.agent.model;

/**
 * Compact, allowlisted booking summary DTO for the Refund Workflow.
 * Never carries sensitive user credentials or payment secrets.
 */
public final class OrderSummary {
    public final int bookingId;
    public final int listingId;
    public final String listingName;
    public final String checkIn;
    public final String checkOut;
    public final int guests;
    public final double totalUsd;
    public final String status;
    public final String refCode;
    public final double refundedUsd;

    public OrderSummary(
            int bookingId,
            int listingId,
            String listingName,
            String checkIn,
            String checkOut,
            int guests,
            double totalUsd,
            String status,
            String refCode,
            double refundedUsd) {
        this.bookingId = bookingId;
        this.listingId = listingId;
        this.listingName = listingName != null ? listingName : "";
        this.checkIn = checkIn != null ? checkIn : "";
        this.checkOut = checkOut != null ? checkOut : "";
        this.guests = guests;
        this.totalUsd = totalUsd;
        this.status = status != null ? status : "";
        this.refCode = refCode != null ? refCode : "";
        this.refundedUsd = refundedUsd;
    }

    public boolean isPaid() {
        return "PAID".equals(status);
    }

    public boolean isCancelled() {
        return "CANCELLED".equals(status);
    }

    public boolean hasValidPaymentRef() {
        return isPaid() && totalUsd > 0 && refCode.length() >= 8;
    }
}
