package com.example.travelingapp.util;

import java.security.MessageDigest;

// Băm mật khẩu bằng SHA-256 để DB không lưu mật khẩu gốc.
// "Muối" (salt) chính là số điện thoại: mỗi người một số khác nhau,
// nên hai người cùng mật khẩu "1234" vẫn ra hai chuỗi băm khác nhau.
public class PasswordUtil {

    public static String hash(String phone, String password) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((phone + ":" + password).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) {
                sb.append(String.format("%02x", b));   // mỗi byte -> 2 ký tự hex
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);   // SHA-256 và UTF-8 luôn có sẵn trên Android
        }
    }
}
