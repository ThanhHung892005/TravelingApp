package com.example.travelingapp.model;

// Một cuộc trò chuyện trong tab Hộp thư (bookingId 0 = hỗ trợ chung)
public final class DemoConversation {
    public final int bookingId;
    public final String subject;
    public final String preview;
    public final String time;

    public DemoConversation(int bookingId, String subject, String preview, String time) {
        this.bookingId = bookingId;
        this.subject = subject;
        this.preview = preview;
        this.time = time;
    }
}
