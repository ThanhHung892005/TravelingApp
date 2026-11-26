package com.example.travelingapp.util;

import java.security.MessageDigest;
import java.security.SecureRandom;

// Băm mật khẩu bằng SHA-256 để DB không lưu mật khẩu gốc.
// "Muối" (salt) là chuỗi ngẫu nhiên riêng của từng tài khoản, lưu cạnh mật khẩu đã băm:
// hai người cùng mật khẩu "1234" vẫn ra hai chuỗi băm khác nhau.
public class PasswordUtil {

    // Tạo muối mới: 16 byte ngẫu nhiên, viết dạng 32 ký tự hex
    public static String newSalt() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return toHex(bytes);
    }

    public static String hash(String salt, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest((salt + ":" + password).getBytes("UTF-8")));
        } catch (Exception e) {
            throw new RuntimeException(e);   // SHA-256 và UTF-8 luôn có sẵn trên Android
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));   // mỗi byte -> 2 ký tự hex
        }
        return sb.toString();
    }
}
