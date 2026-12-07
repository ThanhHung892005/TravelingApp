package com.example.travelingapp.util;

import java.security.SecureRandom;
import java.util.Locale;
import java.util.UUID;

public final class DemoOtp {
    public enum Purpose { LOGIN, REGISTER }
    public enum Result { VERIFIED, WRONG_CODE, LOCKED, EXPIRED, UNAVAILABLE }
    public static final long TTL_MS = 300_000;
    private static final long RESEND_MS = 60_000;
    private static final int MAX_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Challenge current;

    public static final class Challenge {
        public final UUID id = UUID.randomUUID();
        public final String number;
        public final Purpose purpose;
        public final String demoCode;
        public final long issuedAt;
        private int attempts;
        private boolean consumed;

        private Challenge(String number, Purpose purpose, String demoCode, long now) {
            this.number = number;
            this.purpose = purpose;
            this.demoCode = demoCode;
            this.issuedAt = now;
        }

        public boolean expired(long now) {
            return now < issuedAt || now - issuedAt >= TTL_MS;
        }

        public boolean locked() {
            return attempts >= MAX_ATTEMPTS;
        }

        public boolean verified() {
            return consumed;
        }
    }

    public long resendWait(long now) {
        return current == null ? 0 : Math.max(0, RESEND_MS - (now - current.issuedAt));
    }

    public Challenge begin(String number, Purpose purpose, long now) {
        if (!DemoPhoneNumber.SAMPLE.equals(number)) return null;
        if (current != null && !current.verified() && !current.expired(now)
                && current.purpose == purpose && current.number.equals(number)) return current;
        if (resendWait(now) != 0) return null;
        return issue(number, purpose, now);
    }

    public Challenge resend(Challenge previous, long now) {
        if (previous == null || current != previous || previous.verified() || resendWait(now) != 0) return null;
        return issue(previous.number, previous.purpose, now);
    }

    public Result verify(Challenge challenge, String entered, long now) {
        if (challenge == null || current != challenge || challenge.verified()) return Result.UNAVAILABLE;
        if (challenge.expired(now)) return Result.EXPIRED;
        if (challenge.locked()) return Result.LOCKED;
        if (entered == null || !entered.matches("[0-9]{6}")) return Result.UNAVAILABLE;
        if (!challenge.demoCode.equals(entered)) {
            challenge.attempts++;
            return challenge.locked() ? Result.LOCKED : Result.WRONG_CODE;
        }
        challenge.consumed = true;
        return Result.VERIFIED;
    }

    private Challenge issue(String number, Purpose purpose, long now) {
        String previous = current == null ? null : current.demoCode;
        String code;
        do {
            code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        } while (code.equals(previous));
        current = new Challenge(number, purpose, code, now);
        return current;
    }
}
