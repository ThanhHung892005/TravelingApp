package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

// Kiểm tra băm mật khẩu: cùng đầu vào cho cùng kết quả, khác SĐT thì khác kết quả.
public class PasswordUtilTest {

    @Test
    public void hash_cungDauVao_cungKetQua() {
        assertEquals(PasswordUtil.hash("0900000000", "1234"),
                PasswordUtil.hash("0900000000", "1234"));
    }

    @Test
    public void hash_khongPhaiMatKhauGoc_va_dai64KyTu() {
        String h = PasswordUtil.hash("0900000000", "1234");
        assertNotEquals("1234", h);
        assertEquals(64, h.length());   // SHA-256 = 32 byte = 64 ký tự hex
    }

    @Test
    public void hash_cungMatKhauNhungKhacSDT_ketQuaKhacNhau() {
        assertNotEquals(PasswordUtil.hash("0900000000", "1234"),
                PasswordUtil.hash("0900000001", "1234"));
    }

    @Test
    public void hash_khacMatKhau_ketQuaKhacNhau() {
        assertNotEquals(PasswordUtil.hash("0900000000", "1234"),
                PasswordUtil.hash("0900000000", "1235"));
    }
}
