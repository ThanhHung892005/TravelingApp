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
    public static final String DESCRIPTION = "Huỷ trước nhận phòng từ 3 ngày trở lên được hoàn 100%, "
            + "trước 1–2 ngày hoàn 50%, đúng ngày nhận phòng không hoàn.";
    private static final long QUOTE_LIFETIME_MS = 5 * 60_000L;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm (XXX)", Locale.ROOT);

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);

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
            return "Nhận phòng từ " + (BALI_VERSION.equals(version) ? "15:00" : "14:00") + " · Trả phòng trước "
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
                    return "Hoàn 100% trước " + full.format(TIME)
                            + "\nHoàn 50% sau hạn đó và trước " + partial.format(TIME)
                            + "\nKhông hoàn vào ngày nhận phòng hoặc khi không đến.";
                } catch (DateTimeException ignored) {
                    // Without a valid date, show the general rule.
                }
            }
            return BALI_VERSION.equals(version)
                    ? "Hoàn 100% đến 7 ngày trước nhận phòng lúc 15:00. Sau đó hoàn demo 50% trước ngày nhận phòng."
                    : DESCRIPTION;
        }

        // Bản dễ đọc cho khách chưa đặt: bỏ các hạn đã qua
        public String summary(String checkIn, Instant now) {
            try {
                ZonedDateTime full = fullRefundCutoff(checkIn);
                ZonedDateTime start = LocalDate.parse(checkIn).atStartOfDay(zone);
                String end = "Không hoàn tiền nếu huỷ từ ngày nhận phòng hoặc không đến.";
                if (now.isBefore(full.toInstant())) {
                    String until = BALI_VERSION.equals(version)
                            ? full.format(CLOCK) + " ngày " + full.format(DAY) : "ngày " + full.format(DAY);
                    return "Hoàn 100% nếu huỷ trước " + until + ".\nSau đó hoàn 50% đến trước ngày nhận phòng.\n" + end;
                }
                if (now.isBefore(start.toInstant())) {
                    return "Đặt bây giờ: không còn mốc hoàn 100%.\nHoàn 50% nếu huỷ trước ngày "
                            + start.format(DAY) + ".\n" + end;
                }
                return "Đặt bây giờ: huỷ đơn sẽ không được hoàn tiền.";
            } catch (DateTimeException | NullPointerException ignored) {
                return timeline(null);
            }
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
