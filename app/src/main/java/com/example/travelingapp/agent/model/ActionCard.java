package com.example.travelingapp.agent.model;

/**
 * Structured navigation card rendered in AgentChatActivity so users confirm
 * all write operations manually on existing native screens.
 */
public final class ActionCard {

    public enum Type {
        OPEN_BOOKINGS,
        OPEN_DETAIL,
        OPEN_CONFIRM,
        OPEN_POLICY,        // điều khoản chính sách (server trả clauseId)
        OPEN_HOST_REPORT    // báo cáo chủ nhà
    }

    public final Type type;
    public final String title;
    public final String subtitle;
    public final String badgeText;
    public final int bookingId;
    public final int listingId;
    // Chỉ có ở thẻ OPEN_CONFIRM (và OPEN_POLICY): ngày, số khách, số trẻ em, mã điều khoản
    public final String checkIn;
    public final String checkOut;
    public final int guests;
    public final int children;
    public final String clauseId;

    public ActionCard(
            Type type,
            String title,
            String subtitle,
            String badgeText,
            int bookingId,
            int listingId) {
        this(type, title, subtitle, badgeText, bookingId, listingId, "", "", 0, 0, "");
    }

    public ActionCard(
            Type type,
            String title,
            String subtitle,
            String badgeText,
            int bookingId,
            int listingId,
            String checkIn,
            String checkOut,
            int guests,
            int children,
            String clauseId) {
        this.type = type;
        this.checkIn = checkIn != null ? checkIn : "";
        this.checkOut = checkOut != null ? checkOut : "";
        this.guests = guests;
        this.children = children;
        this.clauseId = clauseId != null ? clauseId : "";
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
