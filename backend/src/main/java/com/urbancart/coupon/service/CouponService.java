package com.urbancart.coupon.service;

import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.util.Money;
import com.urbancart.coupon.dto.CouponDtos.CouponRequest;
import com.urbancart.coupon.dto.CouponDtos.CouponResponse;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.repository.CouponRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CouponService {
    private final CouponRepository couponRepository;

    /**
     * Validates a coupon against a merchandise subtotal using server-side
     * coupon data. Never trusts discounts sent by a client.
     */
    @Transactional(readOnly = true)
    public CouponValidation validate(String rawCode, BigDecimal subtotal) {
        String code = Money.normalizeCode(rawCode);
        if (code.isEmpty()) {
            return CouponValidation.invalid("Enter a coupon code.");
        }
        Coupon coupon = couponRepository.findByCodeIgnoreCase(code).orElse(null);
        if (coupon == null || !coupon.isCurrentlyActive(java.time.Instant.now())) {
            return CouponValidation.invalid("That coupon code is not valid.");
        }
        BigDecimal safeSubtotal = subtotal == null ? BigDecimal.ZERO : Money.scale(subtotal);
        if (safeSubtotal.compareTo(coupon.getMinSubtotal()) < 0) {
            BigDecimal remaining = Money.subtract(coupon.getMinSubtotal(), safeSubtotal);
            return CouponValidation.invalid("Add $" + remaining.toPlainString() + " more to use " + coupon.getCode() + ".");
        }
        BigDecimal discount = calculateDiscount(safeSubtotal, coupon);
        return new CouponValidation(true, CouponResponse.from(coupon), discount, coupon.getCode() + " applied - " + coupon.getLabel() + ".");
    }

    public BigDecimal calculateDiscount(BigDecimal subtotal, Coupon coupon) {
        if (coupon == null || subtotal == null) return Money.scale(BigDecimal.ZERO);
        return switch (coupon.getType()) {
            case PERCENT -> Money.scale(subtotal.multiply(coupon.getValue()).divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
            case FIXED -> Money.scale(coupon.getValue().min(subtotal));
            case SHIPPING -> Money.scale(BigDecimal.ZERO);
        };
    }

    public Coupon coupon(CouponValidation validation) {
        if (validation == null || !validation.valid() || validation.coupon() == null) return null;
        return couponRepository.findById(validation.coupon().id()).orElse(null);
    }

    @Transactional(readOnly = true)
    public Coupon requireUsable(String rawCode, BigDecimal subtotal) {
        CouponValidation validation = validate(rawCode, subtotal);
        if (!validation.valid()) {
            throw new BadRequestException("COUPON_INVALID", validation.message());
        }
        return couponRepository.findByCodeIgnoreCase(Money.normalizeCode(rawCode)).orElseThrow();
    }

    @Transactional(readOnly = true)
    public List<CouponResponse> list() {
        return couponRepository.findAll().stream()
                .sorted((a, b) -> a.getCode().compareTo(b.getCode()))
                .map(CouponResponse::from).toList();
    }

    @Transactional
    public CouponResponse create(CouponRequest request) {
        String code = Money.normalizeCode(request.code());
        if (couponRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("COUPON_EXISTS", "A coupon with this code already exists.");
        }
        Coupon coupon = new Coupon();
        coupon.setCode(code);
        apply(coupon, request);
        return CouponResponse.from(couponRepository.save(coupon));
    }

    @Transactional
    public CouponResponse update(UUID id, CouponRequest request) {
        Coupon coupon = couponRepository.findById(id).orElseThrow(() -> new NotFoundException("Coupon not found."));
        String code = Money.normalizeCode(request.code());
        couponRepository.findByCodeIgnoreCase(code).filter(other -> !other.getId().equals(id)).ifPresent(other -> {
            throw new ConflictException("COUPON_EXISTS", "A coupon with this code already exists.");
        });
        coupon.setCode(code);
        apply(coupon, request);
        return CouponResponse.from(couponRepository.save(coupon));
    }

    @Transactional
    public void delete(UUID id) {
        Coupon coupon = couponRepository.findById(id).orElseThrow(() -> new NotFoundException("Coupon not found."));
        couponRepository.delete(coupon);
    }

    private void apply(Coupon coupon, CouponRequest request) {
        Coupon.Type type;
        try {
            type = Coupon.Type.valueOf(request.type().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_COUPON_TYPE", "Coupon type must be PERCENT, FIXED or SHIPPING.");
        }
        if (type == Coupon.Type.PERCENT && (request.value().signum() <= 0 || request.value().compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new BadRequestException("INVALID_COUPON_VALUE", "Percentage coupons must be between 0 and 100.");
        }
        if (type == Coupon.Type.SHIPPING && request.value().signum() != 0) {
            throw new BadRequestException("INVALID_COUPON_VALUE", "Shipping coupons must have a value of 0.");
        }
        if (request.startsAt() != null && request.expiresAt() != null && !request.expiresAt().isAfter(request.startsAt())) {
            throw new BadRequestException("INVALID_COUPON_WINDOW", "Expiry must be after the start date.");
        }
        coupon.setType(type);
        coupon.setValue(Money.scale(request.value()));
        coupon.setMinSubtotal(Money.scale(request.minSubtotal() == null ? BigDecimal.ZERO : request.minSubtotal()));
        coupon.setLabel(request.label().trim());
        coupon.setActive(request.active() == null || request.active());
        coupon.setStartsAt(request.startsAt());
        coupon.setExpiresAt(request.expiresAt());
        coupon.setUsageLimit(request.usageLimit());
    }
}
