package com.urbancart.coupon.service;

import com.urbancart.common.exception.BadRequestException;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.repository.CouponRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CouponServiceTest {

    @Mock
    private CouponRepository couponRepository;

    private CouponService couponService;

    @BeforeEach
    void setUp() {
        couponService = new CouponService(couponRepository);
    }

    private static Coupon coupon(Coupon.Type type, String value) {
        Coupon coupon = new Coupon();
        coupon.setId(UUID.randomUUID());
        coupon.setCode("SAVE10");
        coupon.setType(type);
        coupon.setValue(new BigDecimal(value));
        coupon.setMinSubtotal(BigDecimal.ZERO);
        coupon.setLabel("10% off");
        coupon.setActive(true);
        return coupon;
    }

    @Test
    void calculateDiscountHandlesEveryType() {
        assertThat(couponService.calculateDiscount(new BigDecimal("199.99"), coupon(Coupon.Type.PERCENT, "10")))
                .isEqualByComparingTo("20.00");
        assertThat(couponService.calculateDiscount(new BigDecimal("10.00"), coupon(Coupon.Type.FIXED, "20")))
                .isEqualByComparingTo("10.00");
        assertThat(couponService.calculateDiscount(new BigDecimal("50.00"), coupon(Coupon.Type.SHIPPING, "0")))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void calculateDiscountIsZeroWithoutCouponOrSubtotal() {
        assertThat(couponService.calculateDiscount(new BigDecimal("10"), null)).isEqualByComparingTo("0.00");
        assertThat(couponService.calculateDiscount(null, coupon(Coupon.Type.FIXED, "5")))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void blankCodeIsRejected() {
        CouponValidation result = couponService.validate("   ", new BigDecimal("50"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).isEqualTo("Enter a coupon code.");
    }

    @Test
    void unknownCodeIsRejected() {
        when(couponRepository.findByCodeIgnoreCase("MISSING")).thenReturn(Optional.empty());

        CouponValidation result = couponService.validate("missing", new BigDecimal("50"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).isEqualTo("That coupon code is not valid.");
    }

    @Test
    void expiredInactiveAndExhaustedCouponsAreRejected() {
        Coupon expired = coupon(Coupon.Type.PERCENT, "10");
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(expired));
        assertThat(couponService.validate("SAVE10", new BigDecimal("50")).valid()).isFalse();

        Coupon inactive = coupon(Coupon.Type.PERCENT, "10");
        inactive.setActive(false);
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(inactive));
        assertThat(couponService.validate("SAVE10", new BigDecimal("50")).valid()).isFalse();

        Coupon exhausted = coupon(Coupon.Type.PERCENT, "10");
        exhausted.setUsageLimit(2);
        exhausted.setUsedCount(2);
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(exhausted));
        assertThat(couponService.validate("SAVE10", new BigDecimal("50")).valid()).isFalse();
    }

    @Test
    void notYetStartedCouponIsRejected() {
        Coupon future = coupon(Coupon.Type.PERCENT, "10");
        future.setStartsAt(Instant.now().plusSeconds(3600));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(future));

        assertThat(couponService.validate("SAVE10", new BigDecimal("50")).valid()).isFalse();
    }

    @Test
    void minimumSubtotalIsEnforcedWithHelpfulMessage() {
        Coupon coupon = coupon(Coupon.Type.FIXED, "20");
        coupon.setMinSubtotal(new BigDecimal("150"));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon));

        CouponValidation result = couponService.validate("SAVE10", new BigDecimal("100"));

        assertThat(result.valid()).isFalse();
        assertThat(result.message()).contains("Add $50.00 more").contains("SAVE10");
    }

    @Test
    void validCouponReturnsDiscountAndMessage() {
        Coupon coupon = coupon(Coupon.Type.PERCENT, "10");
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon));

        CouponValidation result = couponService.validate(" save10 ", new BigDecimal("100"));

        assertThat(result.valid()).isTrue();
        assertThat(result.discount()).isEqualByComparingTo("10.00");
        assertThat(result.coupon().code()).isEqualTo("SAVE10");
        assertThat(result.message()).contains("SAVE10").contains("10% off");
    }

    @Test
    void requireUsableThrowsForInvalidCoupon() {
        when(couponRepository.findByCodeIgnoreCase("NOPE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> couponService.requireUsable("NOPE", new BigDecimal("10")))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void requireUsableReturnsTheCouponWhenValid() {
        Coupon coupon = coupon(Coupon.Type.FIXED, "5");
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon));

        assertThat(couponService.requireUsable("SAVE10", new BigDecimal("10"))).isSameAs(coupon);
    }
}
