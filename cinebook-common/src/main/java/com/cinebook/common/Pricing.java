package com.cinebook.common;

/** Shared integer-millime tariff rules, also compiled by the legacy CORBA demonstration. */
public final class Pricing {
    private Pricing() {}

    public static int seatPrice(int base,String format,String category) {
        if (base < 1 || base > 1_000_000) throw new IllegalArgumentException("Invalid base price");
        int formatFee;
        switch (format) {
            case "STANDARD": formatFee=0; break;
            case "3D": formatFee=2000; break;
            case "PREMIUM": formatFee=3000; break;
            case "VIP": formatFee=5000; break;
            default: throw new IllegalArgumentException("Unsupported format");
        }
        int seatFee;
        switch (category) {
            case "UNAVAILABLE":
            case "STANDARD": seatFee=0; break;
            case "VIP": seatFee=4000; break;
            default: throw new IllegalArgumentException("Unsupported seat category");
        }
        return base + formatFee + seatFee;
    }

    public static int quote(int base,String format,String category,int quantity,int discountPercent) {
        if (quantity < 1 || quantity > 12 || discountPercent < 0 || discountPercent > 50)
            throw new IllegalArgumentException("Invalid quote quantity or promotion");
        return (seatPrice(base,format,category)*quantity*(100-discountPercent)+50)/100;
    }
}
