package com.example.travelingapp.util;

import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;

import org.junit.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.Assert.*;

public class CheckoutQuoteTest {
    @Test public void quoteIncludesEightNightsAndFee() {
        Listing stay = bali();
        LocalDate start = LocalDate.now().plusMonths(2);
        CheckoutQuote quote = CheckoutQuote.from(stay, start.toString(), start.plusDays(8).toString(), 2);
        assertNotNull(quote);
        assertEquals(8, quote.nights);
        assertEquals(160, quote.roomTotal, 0.001);
        assertEquals(10, quote.fee, 0.001);
        assertEquals(170, quote.total, 0.001);
    }

    @Test public void changingDatesPriceOrPolicyInvalidatesReviewedQuote() {
        Listing stay = bali();
        LocalDate start = LocalDate.now().plusMonths(2);
        String checkIn = start.toString();
        String checkOut = start.plusDays(8).toString();
        CheckoutQuote reviewed = CheckoutQuote.from(stay, checkIn, checkOut, 2);
        assertEquals(reviewed, CheckoutQuote.from(stay, checkIn, checkOut, 2));
        assertNotEquals(reviewed, CheckoutQuote.from(stay, start.plusDays(1).toString(), checkOut, 2));
        stay.price++;
        assertNotEquals(reviewed, CheckoutQuote.from(stay, checkIn, checkOut, 2));
        stay.price--;
        stay.policyVersion = CancellationPolicy.VERSION;
        assertNotEquals(reviewed, CheckoutQuote.from(stay, checkIn, checkOut, 2));
        stay.policyVersion = null;
        assertNull(CheckoutQuote.from(stay, checkIn, checkOut, 2));
    }

    @Test public void baliFixtureUsesTheSpecifiedCutoffInBaliTime() {
        Booking booking = new Booking();
        booking.policyVersion = CancellationPolicy.BALI_VERSION;
        booking.policyZone = "Asia/Makassar";
        booking.status = Constants.STATUS_PAID;
        booking.checkIn = "2027-05-23";
        booking.checkOut = "2027-05-31";
        booking.total = 170;
        assertEquals(Instant.parse("2027-05-16T07:00:00Z"),
                CancellationPolicy.forBooking(booking).fullRefundCutoff(booking.checkIn).toInstant());
        assertEquals(170, CancellationPolicy.quote(booking, 1, Instant.parse("2027-05-16T06:59:59Z")).refund, 0.001);
        assertEquals(85, CancellationPolicy.quote(booking, 2, Instant.parse("2027-05-16T07:00:00Z")).refund, 0.001);
        assertEquals(0, CancellationPolicy.quote(booking, 3, Instant.parse("2027-05-22T16:00:00Z")).refund, 0.001);
    }

    @Test public void sampleCardUsesMonthBasedExpiryAndMaskedIdentifier() {
        assertFalse(DemoCard.VISA.expired(YearMonth.of(2029, 8)));
        assertTrue(DemoCard.VISA.expired(YearMonth.of(2029, 9)));
        assertTrue(DemoCard.DECLINED.declines);
        assertSame(DemoCard.VISA, DemoCard.fromId("visa-demo"));
        assertNull(DemoCard.fromId("unknown"));
    }

    private Listing bali() {
        Listing stay = new Listing();
        stay.id = 1;
        stay.price = 20;
        stay.guestsMax = 2;
        stay.policyVersion = CancellationPolicy.BALI_VERSION;
        stay.policyZone = "Asia/Makassar";
        return stay;
    }
}
