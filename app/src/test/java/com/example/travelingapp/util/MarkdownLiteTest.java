package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

// Kiểm tra bỏ dấu markdown trong tin trợ lý AI.
public class MarkdownLiteTest {

    @Test
    public void toPlain_boDauDamVaNghieng() {
        assertEquals("3. Lều trong rừng (ID: 12)", MarkdownLite.toPlain("3. **Lều trong rừng** (ID: 12)"));
        assertEquals("(Lưu ý: đã gồm 10%) Bạn muốn xem không?",
                MarkdownLite.toPlain("*(Lưu ý: đã gồm 10%)* Bạn muốn xem không?"));
    }

    @Test
    public void toPlain_gachDauDongVaTieuDe() {
        assertEquals("Kết quả\n• Đà Lạt\n• Hội An", MarkdownLite.toPlain("## Kết quả\n- Đà Lạt\n* Hội An"));
    }

    @Test
    public void toPlain_giuNguyenDauSaoTrongSo() {
        assertEquals("2 * 3 = 6", MarkdownLite.toPlain("2 * 3 = 6"));
        assertEquals("", MarkdownLite.toPlain(null));
    }
}
