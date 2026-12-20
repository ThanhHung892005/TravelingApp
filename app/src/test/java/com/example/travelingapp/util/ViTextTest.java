package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

// Kiểm tra các hàm đổi chữ hiển thị / bỏ dấu dùng cho ô tìm kiếm.
public class ViTextTest {

    @Test
    public void stripAccents_boDauTiengViet() {
        assertEquals("Da Lat", ViText.stripAccents("Đà Lạt"));
        assertEquals("Phu Quoc", ViText.stripAccents("Phú Quốc"));
        assertEquals("ha long", ViText.stripAccents("hạ long"));
    }

    @Test
    public void stripAccents_khongDoiChuKhongDau() {
        assertEquals("Bali", ViText.stripAccents("Bali"));
        assertEquals("", ViText.stripAccents(null));
    }

    @Test
    public void region_cacVungMoi() {
        assertEquals("Việt Nam", ViText.region("Vietnam"));
        assertEquals("Mỹ", ViText.region("USA"));
        assertEquals("Châu Phi", ViText.region("Africa"));
        assertEquals("Toàn quốc", ViText.region("Anywhere"));
        assertEquals("Miền Bắc", ViText.region("North"));
        assertEquals("Miền Trung", ViText.region("Central"));
        assertEquals("Miền Nam", ViText.region("South"));
    }

    @Test
    public void location_namPhiKhongBiDichHaiLan() {
        assertEquals("Cape Town, Nam Phi, Châu Phi",
                ViText.location("Cape Town, South Africa, Africa"));
        assertEquals("Da Lat, Việt Nam, Châu Á", ViText.location("Da Lat, Vietnam, Asia"));
    }

    @Test
    public void locality_boHauToQuocGiaVaChauLuc() {
        assertEquals("Hoi An", ViText.locality("Hoi An, Vietnam, Asia"));
        assertEquals("Hạ Long", ViText.locality("Hạ Long, Việt Nam, Châu Á"));
        assertEquals("Đà Lạt", ViText.locality("Đà Lạt, Vietnam"));
    }
}
