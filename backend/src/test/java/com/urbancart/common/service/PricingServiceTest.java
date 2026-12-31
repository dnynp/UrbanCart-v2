package com.urbancart.common.service;

import com.urbancart.config.AppProperties;
import com.urbancart.coupon.dto.CouponDtos.CouponResponse;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.service.CouponService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PricingServiceTest {

    @Mock
    private CouponService couponService;

    private AppProperties properties;
    private PricingService pricingService;

    @BeforeEach
    void setUp() {
        properties = new AppProperties();
        AppProperties.Commerce commerce = properties.getCommerce();
        commerce.setFreeShippingThreshold(new BigDecimal("200"));
        commerce.setStandardShipping(new BigDecimal("12"));
        commerce.setExpressShipping(new BigDecimal("24"));
        commerce.setTaxRate(new BigDecimal("0.08"));
        pricingService = new PricingService(properties, couponService);
    }

    private static Coupon coupon(Coupon.Type type, String value) {
        Coupon coupon = new Coupon();
        coupon.setCode("TEST10");
        coupon.setType(type);
        coupon.setValue(new BigDecimal(value));
        coupon.setLabel("Test coupon");
        coupon.setActive(true);
        return coupon;
    }

    @Test
    void emptySubtotalNeverChargesShipping() {
        PricingService.PriceBreakdown result = pricingService.calculate(BigDecimal.ZERO, null, "standard");

        assertThat(result.shipping()).isEqualByComparingTo("0.00");
        assertThat(result.tax()).isEqualByComparingTo("0.00");
        assertThat(result.total()).isEqualByComparingTo("0.00");
        assertThat(result.couponCode()).isNull();
    }

    @Test
    void standardShippingIsChargedBelowTheFreeThreshold() {
        PricingService.PriceBreakdown result = pricingService.calculate(new BigDecimal("100"), null, "standard");

        assertThat(result.subtotal()).isEqualByComparingTo("100.00");
        assertThat(result.shipping()).isEqualByComparingTo("12.00");
        assertThat(result.tax()).isEqualByComparingTo("8.00");
        assertThat(result.total()).isEqualByComparingTo("120.00");
        assertThat(result.qualifiesForFreeShipping()).isFalse();
    }

    @Test
    void standardShippingIsFreeAtTheThreshold() {
        PricingService.PriceBreakdown result = pricingService.calculate(new BigDecimal("200"), null, "standard");

        assertThat(result.shipping()).isEqualByComparingTo("0.00");
        assertThat(result.tax()).isEqualByComparingTo("16.00");
        assertThat(result.total()).isEqualByComparingTo("216.00");
        assertThat(result.qualifiesForFreeShipping()).isTrue();
    }

    @Test
    void expressShippingIsAlwaysCharged() {
        PricingService.PriceBreakdown result = pricingService.calculate(new BigDecimal("500"), null, "express");

        assertThat(result.shipping()).isEqualByComparingTo("24.00");
        assertThat(result.shippingMethod()).isEqualTo("express");
    }

    @Test
    void unknownShippingMethodFallsBackToStandard() {
        PricingService.PriceBreakdown result = pricingService.calculate(new BigDecimal("50"), null, "teleport");

        assertThat(result.shippingMethod()).isEqualTo("standard");
        assertThat(result.shipping()).isEqualByComparingTo("12.00");
    }

    @Test
    void percentCouponReducesTaxableSubtotal() {
        Coupon coupon = coupon(Coupon.Type.PERCENT, "10");
        CouponValidation validation = new CouponValidation(true, new CouponResponse(
                null, "TEST10", "PERCENT", new BigDecimal("10"), BigDecimal.ZERO, "Test coupon",
                true, null, null, null, 0, null), new BigDecimal("10.00"), "TEST10 applied");
        when(couponService.validate(eq("TEST10"), any())).thenReturn(validation);
        when(couponService.coupon(validation)).thenReturn(coupon);
        when(couponService.calculateDiscount(any(), eq(coupon))).thenReturn(new BigDecimal("10.00"));

        PricingService.PriceBreakdown result =
                pricingService.calculate(new BigDecimal("100"), "TEST10", "standard");

        assertThat(result.discount()).isEqualByComparingTo("10.00");
        assertThat(result.discountedSubtotal()).isEqualByComparingTo("90.00");
        assertThat(result.tax()).isEqualByComparingTo("7.20");
        assertThat(result.total()).isEqualByComparingTo("109.20");
        assertThat(result.couponCode()).isEqualTo("TEST10");
    }

    @Test
    void shippingCouponWaivesExpressShipping() {
        Coupon coupon = coupon(Coupon.Type.SHIPPING, "0");
        CouponValidation validation = new CouponValidation(true, new CouponResponse(
                null, "TEST10", "SHIPPING", BigDecimal.ZERO, BigDecimal.ZERO, "Free shipping",
                true, null, null, null, 0, null), BigDecimal.ZERO, "Free shipping applied");
        when(couponService.validate(eq("TEST10"), any())).thenReturn(validation);
        when(couponService.coupon(validation)).thenReturn(coupon);
        when(couponService.calculateDiscount(any(), eq(coupon))).thenReturn(BigDecimal.ZERO);

        PricingService.PriceBreakdown result =
                pricingService.calculate(new BigDecimal("50"), "TEST10", "express");

        assertThat(result.shipping()).isEqualByComparingTo("0.00");
        assertThat(result.qualifiesForFreeShipping()).isTrue();
    }

    @Test
    void invalidCouponIsIgnoredAndNotExposed() {
        when(couponService.validate(eq("NOPE"), any()))
                .thenReturn(CouponValidation.invalid("That coupon code is not valid."));

        PricingService.PriceBreakdown result =
                pricingService.calculate(new BigDecimal("100"), "NOPE", "standard");

        assertThat(result.discount()).isEqualByComparingTo("0.00");
        assertThat(result.couponCode()).isNull();
        assertThat(result.couponMessage()).isNull();
    }

    @Test
    void taxIsRoundedHalfUpToTwoDecimals() {
        PricingService.PriceBreakdown result = pricingService.calculate(new BigDecimal("19.99"), null, "standard");

        // 19.99 * 0.08 = 1.5992 -> 1.60
        assertThat(result.tax()).isEqualByComparingTo("1.60");
    }
}
