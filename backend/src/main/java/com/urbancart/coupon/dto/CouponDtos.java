package com.urbancart.coupon.dto;

import com.urbancart.coupon.entity.Coupon;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class CouponDtos {
    private CouponDtos() {
    }

    public record CouponResponse(
            UUID id, String code, String type, BigDecimal value, BigDecimal minSubtotal, String label,
            boolean active, Instant startsAt, Instant expiresAt, Integer usageLimit, int usedCount, Instant createdAt
    ) {
        public static CouponResponse from(Coupon coupon) {
            return new CouponResponse(coupon.getId(), coupon.getCode(), coupon.getType().name(), coupon.getValue(),
                    coupon.getMinSubtotal(), coupon.getLabel(), coupon.isActive(), coupon.getStartsAt(),
                    coupon.getExpiresAt(), coupon.getUsageLimit(), coupon.getUsedCount(), coupon.getCreatedAt());
        }
    }

    public record CouponValidation(
            boolean valid, CouponResponse coupon, BigDecimal discount, String message
    ) {
        public static CouponValidation invalid(String message) {
            return new CouponValidation(false, null, BigDecimal.ZERO, message);
        }
    }

    public record CouponRequest(
            @NotBlank @Size(max = 40) @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Use letters, digits, - or _ only") String code,
            @NotBlank String type,
            @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal value,
            @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal minSubtotal,
            @NotBlank @Size(max = 160) String label,
            Boolean active,
            Instant startsAt,
            Instant expiresAt,
            @Min(1) Integer usageLimit
    ) {
    }
}
