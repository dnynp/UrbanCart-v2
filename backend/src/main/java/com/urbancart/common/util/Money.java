package com.urbancart.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.util.Locale;

public final class Money {
    private Money() {
    }

    public static BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal add(BigDecimal a, BigDecimal b) {
        return scale((a == null ? BigDecimal.ZERO : a).add(b == null ? BigDecimal.ZERO : b));
    }

    public static BigDecimal subtract(BigDecimal a, BigDecimal b) {
        return scale((a == null ? BigDecimal.ZERO : a).subtract(b == null ? BigDecimal.ZERO : b));
    }

    public static BigDecimal multiply(BigDecimal a, int quantity) {
        return scale((a == null ? BigDecimal.ZERO : a).multiply(BigDecimal.valueOf(quantity)));
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ORDER_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public static String orderNumber() {
        StringBuilder builder = new StringBuilder("VY-");
        for (int i = 0; i < 8; i++) {
            builder.append(ORDER_ALPHABET.charAt(RANDOM.nextInt(ORDER_ALPHABET.length())));
        }
        return builder.toString();
    }

    public static String normalizeCode(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    public static String slugify(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-|-$)", "");
    }
}
