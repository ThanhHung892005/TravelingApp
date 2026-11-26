package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Random;

// Kiểm tra các quy tắc nhập liệu của màn đăng ký / đăng nhập và mã OTP.
public class AuthUtilTest {

    @Test
    public void phone_chiChapNhan9Den11ChuSo() {
        assertTrue(AuthUtil.isValidPhone("0900000000"));   // 10 số (tài khoản demo)
        assertTrue(AuthUtil.isValidPhone("123456789"));    // vừa đủ 9
        assertTrue(AuthUtil.isValidPhone("12345678901"));  // vừa đủ 11
        assertFalse(AuthUtil.isValidPhone("12345678"));    // thiếu
        assertFalse(AuthUtil.isValidPhone("123456789012")); // thừa
    }

    @Test
    public void phone_khongChapNhanChuHoacKyTuLa() {
        assertFalse(AuthUtil.isValidPhone("09000abc00"));
        assertFalse(AuthUtil.isValidPhone("+84900000000"));
        assertFalse(AuthUtil.isValidPhone("0900 000 000"));
        assertFalse(AuthUtil.isValidPhone(""));
        assertFalse(AuthUtil.isValidPhone(null));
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
