package com.example.travelingapp.util;

// Ngày và số khách đang chọn ở trang chủ, để tab khác mở chỗ ở đúng theo đó.
public class TripState {
    private static String checkIn, checkOut;
    public static int guests = 2, children = 0;

    public static void set(String in, String out, int g, int c) {
        checkIn = in;
        checkOut = out;
        guests = g;
        children = c;
    }

    // Chưa chọn (hoặc ngày đã qua) thì lấy ngày mai / ngày kia
    public static String checkIn() {
        return fresh() ? checkIn : DateUtil.addDays(1);
    }

    public static String checkOut() {
        return fresh() ? checkOut : DateUtil.addDays(2);
    }

    private static boolean fresh() {
        return checkIn != null && checkIn.compareTo(DateUtil.addDays(0)) >= 0;
    }
}
