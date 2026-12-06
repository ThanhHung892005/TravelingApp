package com.example.travelingapp.util;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

// Các hàm xử lý ngày. Ngày luôn lưu dạng "yyyy-MM-dd" để so sánh chuỗi được.
public class DateUtil {

    private static final SimpleDateFormat FORMAT =
            new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    // Ngày hôm nay + offset ngày, ví dụ addDays(1) = ngày mai
    public static String addDays(int offset) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.DAY_OF_YEAR, offset);
        return FORMAT.format(c.getTime());
    }

    // Format riêng để ĐẾM NGÀY: dùng múi giờ UTC (không có giờ mùa hè) nên mỗi ngày đúng 24 giờ.
    // Nếu dùng múi giờ máy, ngày chuyển giờ mùa hè chỉ có 23 giờ -> bị tính thiếu 1 đêm.
    private static final SimpleDateFormat UTC_FORMAT = createUtcFormat();

    private static SimpleDateFormat createUtcFormat() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f;
    }

    // Số đêm giữa 2 ngày (check-out - check-in). Sai định dạng thì trả 0.
    public static int nights(String checkIn, String checkOut) {
        try {
            Date a = UTC_FORMAT.parse(checkIn);
            Date b = UTC_FORMAT.parse(checkOut);
            long diff = b.getTime() - a.getTime();
            return (int) (diff / (24L * 60 * 60 * 1000));
        } catch (Exception e) {
            return 0;
        }
    }

    // Số ngày từ hôm nay đến ngày nhận phòng (dùng tính hoàn tiền khi huỷ)
    public static int daysUntil(String date) {
        return nights(addDays(0), date);
    }

    // "2026-12-07" -> "07/12/2026" để HIỂN THỊ (lưu và so sánh vẫn dùng yyyy-MM-dd)
    public static String display(String date) {
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}")) return date;
        return date.substring(8, 10) + "/" + date.substring(5, 7) + "/" + date.substring(0, 4);
    }

    // Chuỗi thời gian hiện tại để lưu created_at
    public static String nowText() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
    }
}
