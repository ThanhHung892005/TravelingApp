package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import static org.junit.Assert.assertNull;
import org.junit.Test;

// Kiểm tra hàm ngày: đếm đêm, đếm ngày tới ngày nhận phòng, định dạng yyyy-MM-dd.
public class DateUtilTest {

    @Test
    public void nights_dem3Dem() {
        assertEquals(3, DateUtil.nights("2026-12-01", "2026-12-04"));
    }

    @Test
    public void nights_quaThangVaQuaNam() {
        assertEquals(2, DateUtil.nights("2026-12-31", "2027-01-02"));
    }

    @Test
    public void nights_ngayChuyenGioMuaHe_khongBiThieuDem() {
        // 29/03/2026 là ngày châu Âu chuyển giờ mùa hè (ngày chỉ có 23 giờ)
        assertEquals(2, DateUtil.nights("2026-03-28", "2026-03-30"));
    }

    @Test
    public void nights_saiDinhDang_traVe0() {
        assertEquals(0, DateUtil.nights("abc", "2026-12-04"));
        assertEquals(0, DateUtil.nights("", ""));
    }

    @Test
    public void nights_rejectsImpossibleDates() {
        assertEquals(0, DateUtil.nights("2026-02-29", "2026-03-03"));
    }

    @Test
    public void stayDates_keepsYearsAcrossNewYear() {
        assertEquals("31/12/2026 – 02/01/2027", DateUtil.stayDates("2026-12-31", "2027-01-02"));
        assertEquals("23/05 – 31/05/2027", DateUtil.stayDates("2027-05-23", "2027-05-31"));
    }

    @Test
    public void daysUntil_homNayLa0_ngayMaiLa1() {
        assertEquals(0, DateUtil.daysUntil(DateUtil.addDays(0)));
        assertEquals(1, DateUtil.daysUntil(DateUtil.addDays(1)));
        assertEquals(5, DateUtil.daysUntil(DateUtil.addDays(5)));
    }

    @Test
    public void addDays_dungDinhDangDeSoSanhChuoi() {
        String homNay = DateUtil.addDays(0);
        assertTrue(homNay.matches("\\d{4}-\\d{2}-\\d{2}"));
        // Cùng định dạng nên so sánh chuỗi = so sánh thời gian
        assertTrue(DateUtil.addDays(1).compareTo(homNay) > 0);
    }

    @Test
    public void displayFormat() {
        assertEquals("07/12/2026", DateUtil.display("2026-12-07"));
        assertEquals("abc", DateUtil.display("abc"));
        assertNull(DateUtil.display(null));
    }
}
