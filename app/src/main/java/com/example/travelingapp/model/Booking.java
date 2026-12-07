package com.example.travelingapp.model;

public class Booking {
    public int id;
    public int listingId;
    public String listingName;  // lấy từ bảng Listing khi JOIN
    public String checkIn;      // định dạng yyyy-MM-dd
    public String checkOut;
    public int guests;
    public double total;
    public String status;       // PAID / COMPLETED / CANCELLED
    public String refCode;
    public String listingImage; // tên ảnh drawable của chỗ ở
    public double refund;       // số tiền đã hoàn (đơn huỷ)
    public String guestName;    // tên khách đặt, dùng cho màn đơn của chủ nhà
}
