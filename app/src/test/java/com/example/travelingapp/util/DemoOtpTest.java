package com.example.travelingapp.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class DemoOtpTest {
    private static final String SAMPLE = DemoPhoneNumber.SAMPLE;

    @Test public void normalizesNationalAndFullSample() {
        assertEquals(SAMPLE, DemoPhoneNumber.normalize("(202) 555-0101"));
        assertEquals(SAMPLE, DemoPhoneNumber.normalize("+1 202 555 0101"));
        assertNull(DemoPhoneNumber.normalize("+84 912 345 678"));
        assertNull(DemoPhoneNumber.normalize("202-155-0101"));
        assertNull(DemoPhoneNumber.normalize(""));
    }

    @Test public void rejectsUnsupportedNumbersAndDoesNotResetAttemptsWhenEditing() {
        DemoOtp otp = new DemoOtp();
        assertNull(otp.begin("+12025550100", DemoOtp.Purpose.LOGIN, 100));
        DemoOtp.Challenge first = otp.begin(SAMPLE, DemoOtp.Purpose.LOGIN, 100);
        String wrong = first.demoCode.equals("000000") ? "000001" : "000000";
        for (int i = 0; i < 4; i++) assertEquals(DemoOtp.Result.WRONG_CODE, otp.verify(first, wrong, 200));
        assertSame(first, otp.begin(SAMPLE, DemoOtp.Purpose.LOGIN, 300));
        assertEquals(DemoOtp.Result.LOCKED, otp.verify(first, wrong, 300));
        assertEquals(DemoOtp.Result.LOCKED, otp.verify(first, first.demoCode, 400));
    }

    @Test public void resendUsesCooldownAndCannotReplayOldChallenge() {
        DemoOtp otp = new DemoOtp();
        DemoOtp.Challenge first = otp.begin(SAMPLE, DemoOtp.Purpose.REGISTER, 0);
        assertNull(otp.resend(first, 59_999));
        DemoOtp.Challenge second = otp.resend(first, 60_000);
        assertNotEquals(first.id, second.id);
        assertNotEquals(first.demoCode, second.demoCode);
        assertEquals(DemoOtp.Purpose.REGISTER, second.purpose);
        assertEquals(DemoOtp.Result.UNAVAILABLE, otp.verify(first, first.demoCode, 60_001));
        assertEquals(DemoOtp.Result.VERIFIED, otp.verify(second, second.demoCode, 60_002));
        assertEquals(DemoOtp.Result.UNAVAILABLE, otp.verify(second, second.demoCode, 60_003));
    }

    @Test public void expiredAndOtherPurposeHaveSeparateChallenges() {
        DemoOtp otp = new DemoOtp();
        DemoOtp.Challenge first = otp.begin(SAMPLE, DemoOtp.Purpose.LOGIN, 0);
        assertEquals(DemoOtp.Result.EXPIRED, otp.verify(first, first.demoCode, DemoOtp.TTL_MS));
        assertNull(otp.begin(SAMPLE, DemoOtp.Purpose.REGISTER, 59_999));
        DemoOtp.Challenge second = otp.begin(SAMPLE, DemoOtp.Purpose.REGISTER, DemoOtp.TTL_MS);
        assertEquals(DemoOtp.Purpose.REGISTER, second.purpose);
        assertEquals(DemoOtp.Result.UNAVAILABLE, otp.verify(first, first.demoCode, DemoOtp.TTL_MS));
    }
}
