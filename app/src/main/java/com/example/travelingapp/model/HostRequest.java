package com.example.travelingapp.model;

// Đơn xin làm chủ nhà của một Khách, do Admin duyệt.
public class HostRequest {
    public int id;
    public int userId;
    public String userEmail;     // lấy từ bảng User khi JOIN
    public String fullName;
    public String phone;
    public String address;
    public String description;
    public String status;        // PENDING / APPROVED / REJECTED
    public String reason;        // lý do từ chối (rỗng nếu chưa có)
    public String createdAt;
}
