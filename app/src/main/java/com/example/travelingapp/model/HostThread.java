package com.example.travelingapp.model;

// Một cuộc trò chuyện giữa khách và chủ nhà
public final class HostThread {
    public int listingId;
    public int guestId;
    public int unread;
    public boolean asHost;     // true: tôi là chủ nhà trong cuộc này
    public boolean canSend = true;
    public boolean canReview;  // khách đã ở xong và chưa đánh giá
    public String listingName;
    public String otherName;
    public String preview = "";
    public String time = "";
}
