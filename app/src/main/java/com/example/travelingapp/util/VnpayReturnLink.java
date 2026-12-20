package com.example.travelingapp.util;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VnpayReturnLink {
    private static final Pattern PAYMENT_PATH = Pattern.compile("/vnpay/([0-9a-f]{32})");

    private VnpayReturnLink() {}

    public static String referenceFrom(String url) {
        if (url == null) return null;
        try {
            URI uri = new URI(url);
            if (!"travelingapp".equals(uri.getScheme()) || !"payment".equals(uri.getRawAuthority())) {
                return null;
            }
            Matcher match = PAYMENT_PATH.matcher(uri.getRawPath());
            return match.matches() ? match.group(1) : null;
        } catch (URISyntaxException error) {
            return null;
        }
    }
}
