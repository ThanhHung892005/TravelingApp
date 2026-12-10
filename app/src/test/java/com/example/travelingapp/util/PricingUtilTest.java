package com.example.travelingapp.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

// Kiểm tra quy tắc tiền: tổng tiền, hoàn tiền, định dạng hiển thị.
public class PricingUtilTest {

    @Test
    public void total_nhanDuSoDem_congPhiPhanTram() {
        assertEquals(44.0, PricingUtil.total(20, 2), 0.001);    // 40 + 10%
        assertEquals(27.5, PricingUtil.total(25, 1), 0.001);
    }

    @Test
    public void localizeRefund_doiSangVnd() {
        PricingUtil.setCurrency(PricingUtil.VND);
        try {
            assertEquals("123 - hoàn 1.650.000 ₫.", PricingUtil.localizeRefund("123 - hoàn $66."));
        } finally {
            PricingUtil.setCurrency(PricingUtil.USD);
        }
    }

    @Test
    public void refund_truoc3NgayTroLen_hoan100() {
        assertEquals(100.0, PricingUtil.refund(100, 3), 0.001);
        assertEquals(100.0, PricingUtil.refund(100, 30), 0.001);
    }

    @Test
    public void refund_truoc1Den2Ngay_hoan50() {
        assertEquals(50.0, PricingUtil.refund(100, 2), 0.001);
        assertEquals(50.0, PricingUtil.refund(100, 1), 0.001);
    }

    @Test
    public void refund_satNgay_khongHoan() {
        assertEquals(0.0, PricingUtil.refund(100, 0), 0.001);
        assertEquals(0.0, PricingUtil.refund(100, -2), 0.001);
    }

    @Test
    public void money_soNguyenKhongCoPhanLe_soLeCo2ChuSo() {
        assertEquals("$175", PricingUtil.money(175.0));
        assertEquals("$87.50", PricingUtil.money(87.5));
    }

    @Test
    public void money_vnd_convertsWithDemoRate() {
        PricingUtil.setCurrency(PricingUtil.VND);
        try {
            org.junit.Assert.assertEquals("4.375.000 ₫", PricingUtil.money(175));
        } finally {
            PricingUtil.setCurrency(PricingUtil.USD);
        }
    }
}
