package com.example.travelingapp.util;

// Quy tắc nghiệp vụ về tiền: tính tổng và tính hoàn tiền.
public class PricingUtil {

    // Giá trong hệ thống luôn là USD; VND chỉ để hiển thị theo tỷ giá demo cố định.
    public static final int VND_PER_USD = 25000;
    public static final String USD = "USD";
    public static final String VND = "VND";
    private static String currency = USD;

    public static void setCurrency(String code) {
        currency = VND.equals(code) ? VND : USD;
    }

    public static String currency() {
        return currency;
    }

    // Tổng = số đêm x giá + phí phụ. (Sửa lỗi trong thiết kế: nhiều đêm phải nhân đủ số đêm)
    public static double total(int pricePerNight, int nights) {
        double room = (double) pricePerNight * nights;
        return room + fee(room);
    }

    public static double fee(double room) {
        return Math.round(room * Constants.FEE_PERCENT) / 100.0;
    }

    // Thông báo từ server ghi tiền dạng "hoàn $66": đổi sang loại tiền đang chọn
    public static String localizeRefund(String text) {
        java.util.regex.Matcher match = java.util.regex.Pattern.compile("(hoàn )\\$(\\d+(?:\\.\\d+)?)").matcher(text);
        StringBuffer out = new StringBuffer();
        while (match.find()) {
            String value = match.group(1) + money(Double.parseDouble(match.group(2)));
            match.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(value));
        }
        match.appendTail(out);
        return out.toString();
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

    // Hiển thị tiền: 175.0 -> "$175", 87.5 -> "$87.50"; chọn VND thì "4.375.000 ₫"
    public static String money(double amount) {
        if (VND.equals(currency)) {
            return String.format(new java.util.Locale("vi", "VN"), "%,d ₫", Math.round(amount * VND_PER_USD));
        }
        if (amount == Math.floor(amount)) return "$" + (long) amount;
        return String.format(java.util.Locale.US, "$%.2f", amount);
    }
}
