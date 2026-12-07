package com.example.travelingapp.util;

import org.junit.Test;
import static org.junit.Assert.*;

public class ProfileFieldsTest {
    @Test public void nameValidationCountsUnicodeCodePoints() {
        assertFalse(ProfileFields.validName("  "));
        assertFalse(ProfileFields.validName("😀"));
        assertTrue(ProfileFields.validName("  😀 An  "));
        assertTrue(ProfileFields.validName("😀".repeat(80)));
        assertFalse(ProfileFields.validName("😀".repeat(81)));
    }

    @Test public void initialsUseFirstAndLastWords() {
        assertEquals("NĐ", ProfileFields.initials(" Nguyễn Văn Đạt "));
        assertEquals("A", ProfileFields.initials("An"));
        assertEquals("?", ProfileFields.initials(null));
    }

    @Test public void maskedPhoneExposesOnlyLastFourDigits() {
        assertEquals("••• ••• 0101", ProfileFields.maskedMobile("+12025550101"));
        assertEquals("", ProfileFields.maskedMobile("???"));
        assertEquals("", ProfileFields.maskedMobile(null));
    }
}
