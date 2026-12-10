package com.example.travelingapp.model;

// Một đơn đặt phòng (dữ liệu lấy từ server)
public class Booking {
    // Mã hiển thị cho khách, ví dụ TR-0042
    public static String displayId(int id) {
        return String.format(java.util.Locale.ROOT, "TR-%04d", id);
    }

    public int id;
    public int listingId;
    public String listingName;
    public String checkIn;      // định dạng yyyy-MM-dd
    public String checkOut;
    public int guests;
    public double total;
    public String status;       // PAID / COMPLETED / CANCELLED
    public String refCode;
    public String listingImage; // tên ảnh drawable của chỗ ở
    public String image;        // giống listingImage (tên cũ của các màn mới)
    public String createdAt;
    public double refund;       // số tiền đã hoàn (đơn huỷ)
    public int guestId;         // id khách đặt, để chủ nhà nhắn tin
    public String guestName;    // tên khách đặt, dùng cho màn đơn của chủ nhà
    // Ảnh chụp lúc thanh toán (đơn mẫu cũ có thể trống)
    public String policyVersion;
    public String policyZone;
    public boolean devicePolicyZone;
    public Integer nightlyRate;
    public Double serviceFee;
    public String paymentMethod;
}
