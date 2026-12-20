package com.example.travelingapp.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class VnpayReturnLinkTest {
    private static final String REFERENCE = "3a5b9d7a093f4880b6e3caf50be733bb";
    private static final String LINK = "travelingapp://payment/vnpay/" + REFERENCE;

    @Test public void extractsOnlyReferenceFromReturnLink() {
        assertEquals(REFERENCE, VnpayReturnLink.referenceFrom(LINK));
        assertEquals(REFERENCE, VnpayReturnLink.referenceFrom(LINK + "?status=PAID&bookingId=123"));
    }

    @Test public void rejectsWrongSchemeAuthorityOrPath() {
        assertNull(VnpayReturnLink.referenceFrom("https://payment/vnpay/" + REFERENCE));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://other/vnpay/" + REFERENCE));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://payment:443/vnpay/" + REFERENCE));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://payment/other/" + REFERENCE));
        assertNull(VnpayReturnLink.referenceFrom(LINK + "/extra"));
    }

    @Test public void rejectsMissingOrMalformedReferences() {
        assertNull(VnpayReturnLink.referenceFrom(null));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://payment/vnpay/?reference=" + REFERENCE));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://payment/vnpay/" + REFERENCE.substring(1)));
        assertNull(VnpayReturnLink.referenceFrom("travelingapp://payment/vnpay/%xx"));
    }
}
