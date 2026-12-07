package com.example.travelingapp.model;

public class Booking {
    public static String displayId(int id) {
        return String.format(java.util.Locale.ROOT, "TR-%04d", id);
    }
    public int id;
    public int listingId;
    public String listingName;  // lấy từ bảng Listing khi JOIN
    public String checkIn;      // định dạng yyyy-MM-dd
    public String checkOut;
    public int guests;
    public double total;
    public String status;       // PAID / COMPLETED / CANCELLED
    public String refCode;
    public String image;
    public String createdAt;
    public String policyVersion;
    public String policyZone;
    public boolean devicePolicyZone;
    public double refund;
    public Integer nightlyRate;
    public Double serviceFee;
    public String paymentMethod;
    public String guestName;    // tên khách đặt, dùng cho màn đơn của chủ nhà
}
