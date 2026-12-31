package com.urbancart.common.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MoneyTest {

    @Test
    void scaleRoundsHalfUpAndHandlesNull() {
        assertThat(Money.scale(new BigDecimal("10.005"))).isEqualByComparingTo("10.01");
        assertThat(Money.scale(new BigDecimal("10.004"))).isEqualByComparingTo("10.00");
        assertThat(Money.scale(null)).isEqualByComparingTo("0.00");
    }

    @Test
    void arithmeticTreatsNullAsZeroAndScales() {
        assertThat(Money.add(new BigDecimal("1.10"), new BigDecimal("2.20"))).isEqualByComparingTo("3.30");
        assertThat(Money.add(null, new BigDecimal("5"))).isEqualByComparingTo("5.00");
        assertThat(Money.subtract(new BigDecimal("10"), new BigDecimal("3.335"))).isEqualByComparingTo("6.67");
        assertThat(Money.subtract(null, new BigDecimal("1"))).isEqualByComparingTo("-1.00");
        assertThat(Money.multiply(new BigDecimal("2.50"), 3)).isEqualByComparingTo("7.50");
        assertThat(Money.multiply(null, 4)).isEqualByComparingTo("0.00");
    }

    @Test
    void normalizeCodeTrimsAndUppercases() {
        assertThat(Money.normalizeCode("  welcome10 ")).isEqualTo("WELCOME10");
        assertThat(Money.normalizeCode(null)).isEmpty();
    }

    @Test
    void slugifyProducesUrlSafeLowercase() {
        assertThat(Money.slugify("Halcyon Pro Headphones")).isEqualTo("halcyon-pro-headphones");
        assertThat(Money.slugify("  --Hello, World!! --")).isEqualTo("hello-world");
        assertThat(Money.slugify(null)).isEmpty();
    }

    @Test
    void orderNumberIsWellFormedAndUnique() {
        String first = Money.orderNumber();
        String second = Money.orderNumber();
        assertThat(first).matches("VY-[A-Z2-9]{8}");
        assertThat(first).isNotEqualTo(second);
        assertThat(first).doesNotContain("I", "O", "0", "1");
    }
}
