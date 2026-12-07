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
        return booking.paymentMethod == null ? "Demo payment" : booking.paymentMethod;
    }

    public static String text(Booking booking) {
        String result = "Demo receipt\nBooking #" + Booking.displayId(booking.id)
                + "\nStay · " + booking.listingName
                + "\nDates · " + DateUtil.stayDates(booking.checkIn, booking.checkOut)
                + "\nGuests · " + booking.guests;
        if (booking.nightlyRate != null && booking.serviceFee != null) {
            int nights = DateUtil.nights(booking.checkIn, booking.checkOut);
            result += "\nRoom · " + nights + " × " + PricingUtil.money(booking.nightlyRate)
                    + "\nService fee · " + PricingUtil.money(booking.serviceFee);
        }
        return result + "\nTotal · " + PricingUtil.money(booking.total) + " USD"
                + "\nMethod · " + payment(booking)
                + "\nPayment reference · " + booking.refCode
                + "\nBooked · " + booking.createdAt;
    }
}
