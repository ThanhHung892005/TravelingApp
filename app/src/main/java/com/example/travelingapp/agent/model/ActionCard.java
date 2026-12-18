package com.example.travelingapp.agent.model;

/**
 * Structured navigation card rendered in AgentChatActivity so users confirm
 * all write operations manually on existing native screens.
 */
public final class ActionCard {

    public enum Type {
        OPEN_BOOKINGS,
        OPEN_DETAIL,
        OPEN_CONFIRM
    }

    public final Type type;
    public final String title;
    public final String subtitle;
    public final String badgeText;
    public final int bookingId;
    public final int listingId;

    public ActionCard(
            Type type,
            String title,
            String subtitle,
            String badgeText,
            int bookingId,
            int listingId) {
        this.type = type;
        this.title = title != null ? title : "";
        this.subtitle = subtitle != null ? subtitle : "";
        this.badgeText = badgeText != null ? badgeText : "";
        this.bookingId = bookingId;
        this.listingId = listingId;
    }

    public static ActionCard openBookings(int bookingId, String listingName, String subtitle, String badgeText) {
        String cardTitle = listingName != null && !listingName.isEmpty()
                ? "Mở đơn #" + bookingId + " — " + listingName
                : "Mở danh sách Đơn đặt phòng";
        return new ActionCard(Type.OPEN_BOOKINGS, cardTitle, subtitle, badgeText, bookingId, 0);
    }
}
