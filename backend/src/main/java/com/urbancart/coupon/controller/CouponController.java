package com.urbancart.coupon.controller;

import com.urbancart.common.response.ApiResponse;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.service.CouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/coupons")
@RequiredArgsConstructor
public class CouponController {
    private final CouponService couponService;

    @GetMapping("/validate")
    public ApiResponse<CouponValidation> validate(@RequestParam String code,
                                                  @RequestParam(defaultValue = "0") BigDecimal subtotal) {
        return ApiResponse.ok(couponService.validate(code, subtotal.max(BigDecimal.ZERO)));
    }
}
