package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

// Kiểm tra quy tắc nhập liệu của đơn xin làm chủ nhà và form đăng chỗ ở.
public class HostUtilTest {

    @Test
    public void coordinates() {
        org.junit.Assert.assertEquals("16.4637,107.5909", HostUtil.parseCoordinates(" (16.4637, 107.5909) "));
        org.junit.Assert.assertEquals("", HostUtil.parseCoordinates("  "));
        org.junit.Assert.assertNull(HostUtil.parseCoordinates("91, 10"));
        org.junit.Assert.assertNull(HostUtil.parseCoordinates("Huế"));
    }

    @Test
    public void phone_10SoBatDauBang0() {
        assertTrue(HostUtil.isValidPhone("0912345678"));
        assertTrue(HostUtil.isValidPhone(" 0901234567 "));   // bỏ khoảng trắng hai đầu
        assertFalse(HostUtil.isValidPhone("912345678"));     // thiếu số 0
        assertFalse(HostUtil.isValidPhone("09123456789"));   // 11 số
        assertFalse(HostUtil.isValidPhone("09123abc78"));    // có chữ
        assertFalse(HostUtil.isValidPhone(""));
        assertFalse(HostUtil.isValidPhone(null));
    }

    @Test
    public void diaChiVaMoTa_doDaiHopLe() {
        assertTrue(HostUtil.isValidAddress("Đà Lạt"));
        assertFalse(HostUtil.isValidAddress("abc"));                       // quá ngắn (<5)
        assertFalse(HostUtil.isValidAddress(new String(new char[121]).replace('\0', 'a')));
        assertTrue(HostUtil.isValidDescription("Nhà gỗ ấm cúng"));
        assertFalse(HostUtil.isValidDescription("ngắn quá"));              // <10 ký tự
        assertFalse(HostUtil.isValidDescription(null));
    }

    @Test
    public void lyDoTuChoi_batBuoc() {
        assertTrue(HostUtil.isValidReason("Thiếu thông tin"));
        assertFalse(HostUtil.isValidReason("  "));
        assertFalse(HostUtil.isValidReason(""));
        assertFalse(HostUtil.isValidReason(null));
    }

    @Test
    public void listing_giaVaSoLuong() {
        assertTrue(HostUtil.isValidListingName("Nhà gỗ"));
        assertFalse(HostUtil.isValidListingName("ab"));
        assertTrue(HostUtil.isValidPrice(1));
        assertTrue(HostUtil.isValidPrice(10000));
        assertFalse(HostUtil.isValidPrice(0));        // biên dưới
        assertFalse(HostUtil.isValidPrice(10001));    // biên trên
        assertTrue(HostUtil.isValidGuests(20));
        assertFalse(HostUtil.isValidGuests(0));
        assertFalse(HostUtil.isValidGuests(21));
        assertTrue(HostUtil.isValidCount(0));
        assertFalse(HostUtil.isValidCount(-1));
    }

    @Test
    public void canApply_chiKhachChuaCoDonCho() {
        assertTrue(HostUtil.canApply(Constants.ROLE_GUEST, false));
        assertFalse(HostUtil.canApply(Constants.ROLE_GUEST, true));    // đã có đơn chờ
        assertFalse(HostUtil.canApply(Constants.ROLE_HOST, false));    // đã là chủ nhà
        assertFalse(HostUtil.canApply(Constants.ROLE_ADMIN, false));   // Admin không nộp đơn
        assertFalse(HostUtil.canApply(null, false));
    }

    @Test
    public void khoangLichBan_ngayKetThucPhaiSauNgayBatDau() {
        assertTrue(HostUtil.isValidRange("2026-12-10", "2026-12-12"));
        assertFalse(HostUtil.isValidRange("2026-12-10", "2026-12-10"));   // cùng ngày
        assertFalse(HostUtil.isValidRange("2026-12-12", "2026-12-10"));   // ngược
        assertFalse(HostUtil.isValidRange("", "2026-12-10"));
        assertFalse(HostUtil.isValidRange(null, "2026-12-10"));
    }

    @Test
    public void monthOf_layThangTuNgay() {
        assertEquals("2026-12", HostUtil.monthOf("2026-12-07"));
        assertEquals("", HostUtil.monthOf("12-07"));
        assertEquals("", HostUtil.monthOf(null));
    }

    @Test
    public void stayLimits() {
        String today = "2026-01-01";
        assertTrue(HostUtil.isValidStay("2026-01-01", "2026-01-31", today));    // đúng 30 đêm
        assertFalse(HostUtil.isValidStay("2026-01-01", "2026-02-01", today));   // 31 đêm
        assertFalse(HostUtil.isValidStay("2025-12-31", "2026-01-02", today));   // quá khứ
        assertFalse(HostUtil.isValidStay("2026-12-31", "2027-01-05", today));   // quá 1 năm
        assertTrue(HostUtil.isValidBlock("2026-01-01", "2026-04-01", today));   // đúng 90 ngày
        assertFalse(HostUtil.isValidBlock("2026-01-01", "2026-04-02", today));  // 91 ngày
    }
}
