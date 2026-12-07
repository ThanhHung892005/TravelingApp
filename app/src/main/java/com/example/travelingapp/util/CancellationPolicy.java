package com.example.travelingapp.util;

import com.example.travelingapp.model.Booking;
import com.example.travelingapp.model.Listing;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

public final class CancellationPolicy {
    public static final String VERSION = "local-demo-v1";
    public static final String BALI_VERSION = "local-bali-demo-v2";
    public static final String DESCRIPTION = "Cancel 3 days or more before check-in for a full refund, "
            + "1–2 days before for a 50% refund, or on the check-in date with no refund.";
    private static final long QUOTE_LIFETIME_MS = 5 * 60_000L;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("d MMM uuuu HH:mm (XXX)", Locale.ENGLISH);

    private CancellationPolicy() {}

    public static Terms forStay(Listing stay) {
        return terms(stay.policyVersion, stay.policyZone, stay.policyZone == null);
    }

    public static Terms forBooking(Booking booking) {
        return terms(booking.policyVersion, booking.policyZone, booking.policyZone == null || booking.devicePolicyZone);
    }

    private static Terms terms(String version, String zoneId, boolean deviceZone) {
        if (!VERSION.equals(version) && !BALI_VERSION.equals(version)) return null;
        if (BALI_VERSION.equals(version) && zoneId == null) return null;
        try {
            return new Terms(version, zoneId == null ? ZoneId.systemDefault() : ZoneId.of(zoneId), deviceZone);
        } catch (DateTimeException error) {
            return null;
        }
    }

    public static boolean canCancel(Booking booking) {
        Terms terms = forBooking(booking);
        return terms != null && canCancel(booking, LocalDate.now(terms.zone));
    }

    private static boolean canCancel(Booking booking, LocalDate today) {
        return Constants.STATUS_PAID.equals(booking.status)
                && DateUtil.nights(booking.checkIn, booking.checkOut) > 0
                && booking.checkIn.compareTo(today.toString()) >= 0;
    }

    public static Quote quote(Booking booking, long now) {
        return quote(booking, now, Instant.now());
    }

    static Quote quote(Booking booking, long now, String today) {
        Terms terms = forBooking(booking);
        return terms == null ? null : quote(booking, now, LocalDate.parse(today).atStartOfDay(terms.zone).toInstant());
    }

    static Quote quote(Booking booking, long now, Instant wallTime) {
        Terms terms = forBooking(booking);
        if (terms == null || !canCancel(booking, wallTime.atZone(terms.zone).toLocalDate())) return null;
        return new Quote(booking, terms.refund(booking.total, booking.checkIn, wallTime), now);
    }

    public static final class Terms {
        public final String version;
        public final ZoneId zone;
        public final boolean deviceZone;

        private Terms(String version, ZoneId zone, boolean deviceZone) {
            this.version = version;
            this.zone = zone;
            this.deviceZone = deviceZone;
        }

        public String hours() {
            return "Check-in from " + (BALI_VERSION.equals(version) ? "15:00" : "14:00") + " · Check-out by "
                    + (BALI_VERSION.equals(version) ? "11:00" : "12:00");
        }

        public ZonedDateTime fullRefundCutoff(String checkIn) {
            LocalDate date = LocalDate.parse(checkIn);
            return BALI_VERSION.equals(version)
                    ? date.minusDays(7).atTime(15, 0).atZone(zone)
                    : date.minusDays(2).atStartOfDay(zone);
        }

        public String timeline(String checkIn) {
            if (checkIn != null) {
                try {
                    ZonedDateTime full = fullRefundCutoff(checkIn);
                    ZonedDateTime partial = LocalDate.parse(checkIn).atStartOfDay(zone);
                    return "Full refund before " + full.format(TIME)
                            + "\n50% after the deadline and before " + partial.format(TIME)
                            + "\nNo refund on the check-in date or for a no-show.";
                } catch (DateTimeException ignored) {
                    // Without a valid date, show the general rule.
                }
            }
            return BALI_VERSION.equals(version)
                    ? "Full refund until 7 days before check-in at 15:00. After that the demo refund is 50% before the check-in date."
                    : DESCRIPTION;
        }

        double refund(double amount, String checkIn, Instant now) {
            if (now.isBefore(fullRefundCutoff(checkIn).toInstant())) return amount;
            return now.isBefore(LocalDate.parse(checkIn).atStartOfDay(zone).toInstant()) ? amount * 0.5 : 0;
        }
    }

    public static final class Quote {
        public final int bookingId;
        public final double amountPaid;
        public final double refund;
        private final String policyVersion;
        private final String checkIn;
        private final long issued;

        private Quote(Booking booking, double refund, long issued) {
            bookingId = booking.id;
            amountPaid = booking.total;
            policyVersion = booking.policyVersion;
            checkIn = booking.checkIn;
            this.refund = refund;
            this.issued = issued;
        }

        public boolean matches(Quote current, long now) {
            return current != null && now >= issued && now - issued < QUOTE_LIFETIME_MS
                    && bookingId == current.bookingId && Objects.equals(policyVersion, current.policyVersion)
                    && Objects.equals(checkIn, current.checkIn)
                    && Double.compare(amountPaid, current.amountPaid) == 0
                    && Double.compare(refund, current.refund) == 0;
        }
    }
}
