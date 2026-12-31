package com.urbancart.common.service;

import com.urbancart.config.AppProperties;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.service.CouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Server-side mirror of the storefront pricing rules. Every monetary value is
 * derived here from authoritative product prices, coupons and configuration.
 */
@Service
@RequiredArgsConstructor
public class PricingService {
    private final AppProperties properties;
    private final CouponService couponService;

    public PriceBreakdown calculate(BigDecimal subtotal, String couponCode, String shippingMethod) {
        AppProperties.Commerce commerce = properties.getCommerce();
        BigDecimal safeSubtotal = scale(subtotal == null ? BigDecimal.ZERO : subtotal);
        String method = "express".equalsIgnoreCase(shippingMethod) ? "express" : "standard";

        CouponValidation validation = couponCode == null || couponCode.isBlank()
                ? CouponValidation.invalid("") : couponService.validate(couponCode, safeSubtotal);
        Coupon coupon = null;
        BigDecimal discount = BigDecimal.ZERO;
        if (validation.valid()) {
            coupon = couponService.coupon(validation);
            discount = scale(couponService.calculateDiscount(safeSubtotal, coupon));
        }
        String appliedCode = coupon != null ? coupon.getCode() : null;
        BigDecimal discounted = scale(safeSubtotal.subtract(discount).max(BigDecimal.ZERO));
        boolean freeShippingCoupon = coupon != null && coupon.getType() == Coupon.Type.SHIPPING;
        boolean freeStandard = discounted.compareTo(commerce.getFreeShippingThreshold()) >= 0;

        BigDecimal shipping = BigDecimal.ZERO;
        if (safeSubtotal.signum() > 0) {
            if (freeShippingCoupon) {
                shipping = BigDecimal.ZERO;
            } else if ("express".equals(method)) {
                shipping = scale(commerce.getExpressShipping());
            } else {
                shipping = freeStandard ? BigDecimal.ZERO : scale(commerce.getStandardShipping());
            }
        }
        BigDecimal tax = scale(discounted.multiply(commerce.getTaxRate()).setScale(2, RoundingMode.HALF_UP));
        BigDecimal total = scale(discounted.add(shipping).add(tax));
        return new PriceBreakdown(safeSubtotal, discount, discounted, shipping, tax, total, appliedCode, method,
                freeStandard || freeShippingCoupon, validation.valid() ? validation.message() : null);
    }

    private BigDecimal scale(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    public record PriceBreakdown(
            BigDecimal subtotal, BigDecimal discount, BigDecimal discountedSubtotal, BigDecimal shipping,
            BigDecimal tax, BigDecimal total, String couponCode, String shippingMethod,
            boolean qualifiesForFreeShipping, String couponMessage
    ) {
    }
}
