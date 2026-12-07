package com.example.travelingapp.model;

public class User {
    public int id;
    public String name;
    public String email;   // cũng là tên đăng nhập
    public String role;    // GUEST / HOST / ADMIN (xem Constants)
    public String phone;   // có thể rỗng; bắt buộc khi nộp đơn làm chủ nhà
    public boolean locked; // true: bị Admin khoá, không đăng nhập được
    public String contactEmail = ""; // email liên hệ (tuỳ chọn)
    public String mobile = "";       // số điện thoại demo (đăng nhập bằng SĐT)
    public boolean hasAvatar;
}
