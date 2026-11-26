package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

// Kiểm tra băm mật khẩu: cùng muối + mật khẩu cho cùng kết quả, khác muối thì khác kết quả.
public class PasswordUtilTest {

    @Test
    public void hash_cungDauVao_cungKetQua() {
        assertEquals(PasswordUtil.hash("muoi1", "1234"), PasswordUtil.hash("muoi1", "1234"));
    }

    @Test
    public void hash_khongPhaiMatKhauGoc_va_dai64KyTu() {
        String h = PasswordUtil.hash("muoi1", "1234");
        assertNotEquals("1234", h);
        assertEquals(64, h.length());   // SHA-256 = 32 byte = 64 ký tự hex
    }

    @Test
    public void hash_cungMatKhauNhungKhacMuoi_ketQuaKhacNhau() {
        assertNotEquals(PasswordUtil.hash("muoi1", "1234"), PasswordUtil.hash("muoi2", "1234"));
    }

    @Test
    public void hash_khacMatKhau_ketQuaKhacNhau() {
        assertNotEquals(PasswordUtil.hash("muoi1", "1234"), PasswordUtil.hash("muoi1", "1235"));
    }

    @Test
    public void newSalt_dai32KyTuHex_vaMoiLanMotKhac() {
        String a = PasswordUtil.newSalt();
        String b = PasswordUtil.newSalt();
        assertEquals(32, a.length());
        assertEquals(true, a.matches("[0-9a-f]{32}"));
        assertNotEquals(a, b);
    }

    @Test
    public void hash_muoiCuLaSDT_vanTuongThichTaiKhoanCu() {
        // Tài khoản tạo ở bản cũ băm "SĐT:mật khẩu". Muối cũ được giữ nguyên khi nâng cấp DB,
        // nên giá trị băm này KHÔNG được đổi, nếu không tài khoản cũ sẽ không đăng nhập được.
        assertEquals("dcb6f538933c17f232839ff6bb0b857b80ea66df8b76c0c816a9088639ffd900",
                PasswordUtil.hash("0900000000", "1234"));
    }
}
