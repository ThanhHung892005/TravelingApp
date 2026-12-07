package com.example.travelingapp.model;

// Một tin nhắn trong cuộc trò chuyện hỗ trợ (demo)
public final class DemoMessage {
    public final long rowId;
    public final String text;
    public final String time;

    public DemoMessage(long rowId, String text, String time) {
        this.rowId = rowId;
        this.text = text;
        this.time = time;
    }
}
