package com.example.travelingapp.util;

import java.util.Random;

// Các hàm kiểm tra dữ liệu đăng ký / đăng nhập và tạo mã OTP.
// Viết riêng thành hàm thuần Java (không dùng Android) để có thể unit test.
public class AuthUtil {

    // SĐT: chỉ gồm chữ số, dài 9-11 ký tự
    public static boolean isValidPhone(String phone) {
        return phone != null && phone.matches("\\d{9,11}");
    }

    // Tên: sau khi bỏ khoảng trắng hai đầu phải dài 2-50 ký tự
    public static boolean isValidName(String name) {
        if (name == null) return false;
        int len = name.trim().length();
        return len >= 2 && len <= 50;
    }

    // Mật khẩu: tối thiểu 4 ký tự (tài khoản demo dùng "1234")
    public static boolean isValidPassword(String password) {
        return password != null && password.length() >= 4;
    }

    // Mã OTP mô phỏng: 4 chữ số, từ 1000 đến 9999 (không bắt đầu bằng 0)
    public static String newOtp(Random random) {
        return String.valueOf(1000 + random.nextInt(9000));
    }
}
