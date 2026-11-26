package com.example.travelingapp.util;

import java.util.Locale;
import java.util.Random;

// Các hàm kiểm tra dữ liệu đăng ký / đăng nhập và tạo mã OTP.
// Viết riêng thành hàm thuần Java (không dùng Android) để có thể unit test.
public class AuthUtil {

    // Chỉ nhận địa chỉ Gmail: phần tên 3-64 ký tự gồm chữ, số, dấu . _ + -
    // (muốn nhận mọi loại email thì đổi "gmail\\.com" thành "[a-z0-9.-]+\\.[a-z]{2,}")
    private static final String GMAIL_REGEX = "[a-z0-9._+-]{3,64}@gmail\\.com";

    // Chuẩn hoá trước khi so sánh/lưu: bỏ khoảng trắng hai đầu, chuyển chữ thường.
    // Gmail không phân biệt hoa thường nên "Demo@Gmail.com" và "demo@gmail.com" là một.
    public static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.US);
    }

    public static boolean isValidEmail(String email) {
        return normalizeEmail(email).matches(GMAIL_REGEX);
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
