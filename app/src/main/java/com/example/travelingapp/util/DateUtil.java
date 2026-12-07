package com.example.travelingapp.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

public class DateUtil {
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.US);
    private static final DateTimeFormatter SHORT_DATE = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH);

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

    public static String stayDates(String checkIn, String checkOut) {
        if (checkIn == null || checkOut == null) return "Dates unavailable";
        try {
            LocalDate from = LocalDate.parse(checkIn);
            LocalDate to = LocalDate.parse(checkOut);
            if (from.getYear() == to.getYear() && from.getMonth() == to.getMonth()) {
                return from.getDayOfMonth() + "–" + to.format(FULL_DATE);
            }
            DateTimeFormatter start = from.getYear() == to.getYear() ? SHORT_DATE : FULL_DATE;
            return from.format(start) + " – " + to.format(FULL_DATE);
        } catch (DateTimeParseException error) {
            return "Dates unavailable";
        }
    }
}
