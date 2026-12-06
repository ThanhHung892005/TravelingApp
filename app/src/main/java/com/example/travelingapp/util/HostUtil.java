package com.example.travelingapp.util;

// Các hàm kiểm tra dữ liệu cho chủ nhà: đơn xin làm chủ nhà và form đăng chỗ ở.
// Viết thành hàm thuần Java (không dùng Android) để unit test được.
public class HostUtil {

    // Số điện thoại Việt Nam: 10 chữ số, bắt đầu bằng 0
    public static boolean isValidPhone(String phone) {
        return phone != null && phone.trim().matches("0\\d{9}");
    }

    public static boolean isValidAddress(String address) {
        return lengthBetween(address, 5, 120);
    }

    public static boolean isValidDescription(String text) {
        return lengthBetween(text, 10, 300);
    }

    public static boolean isValidListingName(String name) {
        return lengthBetween(name, 3, 60);
    }

    // Lý do từ chối: bắt buộc, tối đa 200 ký tự
    public static boolean isValidReason(String reason) {
        return lengthBetween(reason, 3, 200);
    }

    // Giá mỗi đêm (USD): 1 .. 10000
    public static boolean isValidPrice(int price) {
        return price >= 1 && price <= 10000;
    }

    // Số khách tối đa: 1 .. 20
    public static boolean isValidGuests(int guests) {
        return guests >= 1 && guests <= 20;
    }

    // Số phòng ngủ / giường / phòng tắm: 0 .. 20 (dùng chung)
    public static boolean isValidCount(int n) {
        return n >= 0 && n <= 20;
    }

    // Chỉ Khách (GUEST) chưa có đơn chờ duyệt mới được nộp đơn làm chủ nhà
    public static boolean canApply(String role, boolean hasPendingRequest) {
        return Constants.ROLE_GUEST.equals(role) && !hasPendingRequest;
    }

    // Khoảng lịch bận hợp lệ: ngày kết thúc phải sau ngày bắt đầu (so sánh chuỗi yyyy-MM-dd)
    public static boolean isValidRange(String from, String to) {
        return from != null && to != null && !from.isEmpty() && from.compareTo(to) < 0;
    }

    // Kỳ ở hợp lệ: không ở quá khứ, 1..30 đêm, trả phòng trong vòng 1 năm ("today" truyền vào để test)
    public static boolean isValidStay(String checkIn, String checkOut, String today) {
        if (!isValidRange(checkIn, checkOut) || checkIn.compareTo(today) < 0) return false;
        int nights = DateUtil.nights(checkIn, checkOut);
        return nights >= 1 && nights <= Constants.MAX_NIGHTS
                && DateUtil.nights(today, checkOut) <= Constants.MAX_DAYS_AHEAD;
    }

    // Lịch bận hợp lệ: như trên nhưng tối đa 90 ngày một lần
    public static boolean isValidBlock(String from, String to, String today) {
        if (!isValidRange(from, to) || from.compareTo(today) < 0) return false;
        return DateUtil.nights(from, to) <= Constants.MAX_BLOCK_DAYS
                && DateUtil.nights(today, to) <= Constants.MAX_DAYS_AHEAD;
    }

    // "2025-03-15" -> "2025-03" (gom doanh thu theo tháng)
    public static String monthOf(String date) {
        return date != null && date.length() >= 7 ? date.substring(0, 7) : "";
    }

    private static boolean lengthBetween(String s, int min, int max) {
        if (s == null) return false;
        int len = s.trim().length();
        return len >= min && len <= max;
    }
}
