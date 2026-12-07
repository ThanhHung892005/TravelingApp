package com.example.travelingapp.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

public class DateUtil {
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.US);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("dd/MM", Locale.ROOT);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);

    public static String addDays(int offset) {
        return LocalDate.now().plusDays(offset).toString();
    }

    public static int nights(String checkIn, String checkOut) {
        if (checkIn == null || checkOut == null) return 0;
        try {
            long days = ChronoUnit.DAYS.between(LocalDate.parse(checkIn), LocalDate.parse(checkOut));
            return days < Integer.MIN_VALUE || days > Integer.MAX_VALUE ? 0 : (int) days;
        } catch (DateTimeParseException error) {
            return 0;
        }
    }

    public static int daysUntil(String date) {
        return nights(addDays(0), date);
    }

    public static String nowText() {
        return LocalDateTime.now().format(TIMESTAMP);
    }

    // "2026-12-07" -> "07/12/2026" để HIỂN THỊ (lưu và so sánh vẫn dùng yyyy-MM-dd)
    public static String display(String date) {
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}")) return date;
        return date.substring(8, 10) + "/" + date.substring(5, 7) + "/" + date.substring(0, 4);
    }

    public static String stayDates(String checkIn, String checkOut) {
        if (checkIn == null || checkOut == null) return "Chưa có ngày";
        try {
            LocalDate from = LocalDate.parse(checkIn);
            LocalDate to = LocalDate.parse(checkOut);
            // Kiểu Việt Nam: 09/12 – 10/12/2026 (khác năm thì ghi đủ năm cả hai ngày)
            DateTimeFormatter start = from.getYear() == to.getYear() ? SHORT_DATE : FULL_DATE;
            return from.format(start) + " – " + to.format(FULL_DATE);
        } catch (DateTimeParseException error) {
            return "Chưa có ngày";
        }
    }
}
