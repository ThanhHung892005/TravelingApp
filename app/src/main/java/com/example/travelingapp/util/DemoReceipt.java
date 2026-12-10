package com.example.travelingapp.util;

import com.example.travelingapp.model.Booking;

public final class DemoReceipt {
    private DemoReceipt() {}

    public static boolean available(Booking booking) {
        if (booking == null || booking.refCode == null || booking.refCode.isEmpty()) return false;
        return Constants.STATUS_PAID.equals(booking.status) || Constants.STATUS_COMPLETED.equals(booking.status)
                || Constants.STATUS_CANCELLED.equals(booking.status);
    }

    public static String payment(Booking booking) {
        return booking.paymentMethod == null || booking.paymentMethod.isEmpty()
                ? "Không lưu phương thức (đơn cũ)" : booking.paymentMethod;
    }

    public static String text(Booking booking) {
        String result = "Biên lai demo\nĐơn #" + Booking.displayId(booking.id)
                + "\nChỗ ở · " + booking.listingName
                + "\nNgày · " + DateUtil.stayDates(booking.checkIn, booking.checkOut)
                + "\nKhách · " + booking.guests;
        if (booking.nightlyRate != null && booking.serviceFee != null) {
            int nights = DateUtil.nights(booking.checkIn, booking.checkOut);
            result += "\nPhòng · " + nights + " × " + PricingUtil.money(booking.nightlyRate)
                    + "\nPhí dịch vụ · " + PricingUtil.money(booking.serviceFee);
        }
        return result + "\nTổng · " + PricingUtil.money(booking.total)
                + "\nPhương thức · " + payment(booking)
                + "\nMã thanh toán · " + booking.refCode
                + "\nĐặt lúc · " + booking.createdAt;
    }
}
