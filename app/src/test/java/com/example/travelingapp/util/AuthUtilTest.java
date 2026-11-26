package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

// Kiểm tra các quy tắc nhập liệu (Gmail, tên, mật khẩu) của màn đăng ký / đăng nhập và mã OTP.
public class AuthUtilTest {

    @Test
    public void email_chiChapNhanGmail() {
        assertTrue(AuthUtil.isValidEmail("demo@gmail.com"));        // tài khoản demo
        assertTrue(AuthUtil.isValidEmail("nguyen.van.a+tv@gmail.com"));
        assertFalse(AuthUtil.isValidEmail("demo@yahoo.com"));       // không phải Gmail
        assertFalse(AuthUtil.isValidEmail("demo@gmail.com.vn"));
        assertFalse(AuthUtil.isValidEmail("@gmail.com"));           // thiếu phần tên
        assertFalse(AuthUtil.isValidEmail("ab@gmail.com"));         // tên quá ngắn (<3)
    }

    @Test
    public void email_khongChapNhanKhoangTrangHoacKyTuLaOGiua() {
        assertFalse(AuthUtil.isValidEmail("de mo@gmail.com"));
        assertFalse(AuthUtil.isValidEmail("demo@@gmail.com"));
        assertFalse(AuthUtil.isValidEmail("demo"));
        assertFalse(AuthUtil.isValidEmail(""));
        assertFalse(AuthUtil.isValidEmail(null));
    }

    @Test
    public void email_chuanHoaBoKhoangTrangVaChuHoa() {
        assertEquals("demo@gmail.com", AuthUtil.normalizeEmail("  Demo@Gmail.COM "));
        assertTrue(AuthUtil.isValidEmail("  Demo@Gmail.COM "));
        assertEquals("", AuthUtil.normalizeEmail(null));
    }

    @Test
    public void name_dai2Den50KyTu_boKhoangTrangHaiDau() {
        assertTrue(AuthUtil.isValidName("An"));
        assertTrue(AuthUtil.isValidName("  Nguyễn Văn A  "));
        assertFalse(AuthUtil.isValidName("A"));
        assertFalse(AuthUtil.isValidName("   "));
        assertFalse(AuthUtil.isValidName(new String(new char[51]).replace('\0', 'a')));
        assertFalse(AuthUtil.isValidName(null));
    }

    @Test
    public void password_toiThieu4KyTu() {
        assertTrue(AuthUtil.isValidPassword("1234"));      // mật khẩu demo
        assertFalse(AuthUtil.isValidPassword("123"));
        assertFalse(AuthUtil.isValidPassword(""));
        assertFalse(AuthUtil.isValidPassword(null));
    }

    @Test
    public void otp_luon4ChuSoVaKhongBatDauBang0() {
        Random random = new Random(42);   // seed cố định để test lặp lại được
        for (int i = 0; i < 1000; i++) {
            String otp = AuthUtil.newOtp(random);
            assertEquals(4, otp.length());
            assertTrue(otp.matches("[1-9]\\d{3}"));
        }
    }
}
