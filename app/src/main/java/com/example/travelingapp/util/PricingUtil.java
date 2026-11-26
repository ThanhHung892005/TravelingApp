package com.example.travelingapp.util;

// Quy tắc nghiệp vụ về tiền: tính tổng và tính hoàn tiền.
public class PricingUtil {

    // Tổng = số đêm x giá + phí phụ. (Sửa lỗi trong thiết kế: nhiều đêm phải nhân đủ số đêm)
    public static double total(int pricePerNight, int nights) {
        return (double) pricePerNight * nights + Constants.EXTRA_FEES;
    }

    // Chính sách huỷ đơn giản:
    //  - Huỷ trước >= 3 ngày: hoàn 100%
    //  - Huỷ trước 1-2 ngày : hoàn 50%
    //  - Huỷ sát ngày       : không hoàn
    public static double refund(double total, int daysBeforeCheckIn) {
        if (daysBeforeCheckIn >= 3) return total;
        if (daysBeforeCheckIn >= 1) return total * 0.5;
        return 0;
    }

    // Hiển thị tiền: 175.0 -> "$175", 87.5 -> "$87.50"
    public static String money(double amount) {
        if (amount == Math.floor(amount)) return "$" + (long) amount;
        return String.format(java.util.Locale.US, "$%.2f", amount);
    }

    public static String policyText() {
        return "Huỷ trước 3 ngày: hoàn 100%. Huỷ trước 1-2 ngày: hoàn 50%. Huỷ sát ngày: không hoàn.";
    }
}
