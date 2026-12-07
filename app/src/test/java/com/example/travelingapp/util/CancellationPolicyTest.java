package com.example.travelingapp.util;

import com.example.travelingapp.model.Booking;
import org.junit.Test;
import static org.junit.Assert.*;

public class CancellationPolicyTest {
    @Test public void matchingQuoteExpiresAfterFiveMinutes() {
        Booking booking = booking();
        CancellationPolicy.Quote quote = CancellationPolicy.quote(booking, 1000, "2027-05-16");
        assertEquals(170, quote.refund, 0.001);
        assertTrue(quote.matches(CancellationPolicy.quote(booking, 300_999, "2027-05-16"), 300_999));
        assertFalse(quote.matches(CancellationPolicy.quote(booking, 301_000, "2027-05-16"), 301_000));
    }

    @Test public void changeOfFeeOrBookingRequiresNewQuote() {
        Booking booking = booking();
        CancellationPolicy.Quote quote = CancellationPolicy.quote(booking, 1000, "2027-05-20");
        CancellationPolicy.Quote changed = CancellationPolicy.quote(booking, 2000, "2027-05-21");
        assertEquals(85, changed.refund, 0.001);
        assertFalse(quote.matches(changed, 2000));
        booking.id++;
        assertFalse(quote.matches(CancellationPolicy.quote(booking, 2000, "2027-05-20"), 2000));
        booking.status = Constants.STATUS_CANCELLED;
        assertNull(CancellationPolicy.quote(booking, 2000, "2027-05-20"));
    }

    private Booking booking() {
        Booking booking = new Booking();
        booking.id = 1027;
        booking.checkIn = "2027-05-23";
        booking.checkOut = "2027-05-31";
        booking.status = Constants.STATUS_PAID;
        booking.policyVersion = CancellationPolicy.VERSION;
        booking.total = 170;
        return booking;
    }
}
