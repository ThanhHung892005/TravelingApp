package com.example.travelingapp.agent.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Converged read-only Logical Graph DTO combining User -> Booking -> Listing
 * and cancellation/refund history in a single query pass.
 * Strictly excludes User.password and User.salt.
 */
public final class RefundFacts {
    public final int userId;
    public final boolean userFound;
    public final String userName;
    public final String role;
    public final boolean locked;
    public final List<OrderSummary> paidOrders;
    public final OrderSummary targetOrder; // nullable if not matched or not requested
    public final int cancelledCount;
    public final double totalRefundedUsd;

    public RefundFacts(
            int userId,
            boolean userFound,
            String userName,
            String role,
            boolean locked,
            List<OrderSummary> paidOrders,
            OrderSummary targetOrder,
            int cancelledCount,
            double totalRefundedUsd) {
        this.userId = userId;
        this.userFound = userFound;
        this.userName = userName != null ? userName : "";
        this.role = role != null ? role : "";
        this.locked = locked;
        this.paidOrders = paidOrders == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(paidOrders));
        this.targetOrder = targetOrder;
        this.cancelledCount = Math.max(0, cancelledCount);
        this.totalRefundedUsd = Math.max(0.0, totalRefundedUsd);
    }

    public static RefundFacts invalidUser(int userId) {
        return new RefundFacts(userId, false, "", "", true, Collections.emptyList(), null, 0, 0.0);
    }

    public boolean isHighCancelRisk() {
        return cancelledCount >= 3;
    }
}
