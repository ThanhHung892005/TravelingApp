package com.example.travelingapp.model;

// Một thông báo (có thể gắn với một đơn đặt)
public class FeedItem {
    public int id;
    public int bookingId;     // 0 nếu không gắn với đơn nào
    public String title;
    public String body;
    public String time;
    public boolean unread;
    public String eventKey;
}
