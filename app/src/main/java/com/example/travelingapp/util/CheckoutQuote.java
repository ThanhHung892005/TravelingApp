package com.example.travelingapp.util;

import com.example.travelingapp.model.Listing;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;

public final class CheckoutQuote implements Serializable {
    private static final long serialVersionUID = 1L;
    public static final String EXTRA = "checkout_quote";

    public final int stayId;
    public final String checkIn;
    public final String checkOut;
    public final int guests;
    public final int nights;
    public final int nightlyRate;
    public final String policyVersion;
    public final String policyZone;
    public final boolean devicePolicyZone;
    public final double roomTotal;
    public final double fee;
    public final double total;

    private CheckoutQuote(Listing stay, String checkIn, String checkOut, int guests,
                          int nights, CancellationPolicy.Terms terms) {
        stayId = stay.id;
        this.checkIn = checkIn;
        this.checkOut = checkOut;
        this.guests = guests;
        this.nights = nights;
        nightlyRate = stay.price;
        policyVersion = terms.version;
        policyZone = terms.zone.getId();
        devicePolicyZone = terms.deviceZone;
        roomTotal = (double) nightlyRate * nights;
        fee = PricingUtil.fee(roomTotal);
        total = PricingUtil.total(nightlyRate, nights);
    }

    public static CheckoutQuote from(Listing stay, String checkIn, String checkOut, int guests) {
        if (stay == null || stay.hidden || guests < 1 || guests > stay.guestsMax || stay.price < 0) return null;
        int nights = DateUtil.nights(checkIn, checkOut);
        CancellationPolicy.Terms terms = CancellationPolicy.forStay(stay);
        if (terms == null || nights <= 0 || checkIn.compareTo(LocalDate.now(terms.zone).toString()) < 0) return null;
        return new CheckoutQuote(stay, checkIn, checkOut, guests, nights, terms);
    }

    @Override public boolean equals(Object other) {
        if (!(other instanceof CheckoutQuote)) return false;
        CheckoutQuote quote = (CheckoutQuote) other;
        return stayId == quote.stayId && guests == quote.guests && nights == quote.nights
                && nightlyRate == quote.nightlyRate && Double.compare(fee, quote.fee) == 0
                && devicePolicyZone == quote.devicePolicyZone
                && Objects.equals(checkIn, quote.checkIn) && Objects.equals(checkOut, quote.checkOut)
                && Objects.equals(policyVersion, quote.policyVersion) && Objects.equals(policyZone, quote.policyZone);
    }

    @Override public int hashCode() {
        return Objects.hash(stayId, checkIn, checkOut, guests, nights, nightlyRate, fee,
                policyVersion, policyZone, devicePolicyZone);
    }
}
