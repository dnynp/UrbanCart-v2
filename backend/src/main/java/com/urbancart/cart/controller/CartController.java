package com.urbancart.cart.controller;

import com.urbancart.cart.dto.CartDtos.*;
import com.urbancart.cart.service.CartService;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/cart")
@RequiredArgsConstructor
public class CartController {
    private final CartService cartService;

    @GetMapping
    public ApiResponse<CartResponse> getCart() {
        return ApiResponse.ok(cartService.getCart(SecurityUtils.requireUserId(), null));
    }

    @PostMapping("/items")
    public ApiResponse<CartResponse> addItem(@Valid @RequestBody AddToCartRequest request) {
        return ApiResponse.ok(cartService.addItem(SecurityUtils.requireUserId(), request));
    }

    @PatchMapping("/items/{itemId}")
    public ApiResponse<CartResponse> updateItem(@PathVariable UUID itemId,
                                                @Valid @RequestBody UpdateCartItemRequest request) {
        return ApiResponse.ok(cartService.updateItem(SecurityUtils.requireUserId(), itemId, request));
    }

    @DeleteMapping("/items/{itemId}")
    public ApiResponse<CartResponse> removeItem(@PathVariable UUID itemId) {
        return ApiResponse.ok(cartService.removeItem(SecurityUtils.requireUserId(), itemId));
    }

    @DeleteMapping
    public ApiResponse<CartResponse> clear() {
        return ApiResponse.ok(cartService.clear(SecurityUtils.requireUserId()));
    }

    @PostMapping("/coupon")
    public ApiResponse<CartResponse> applyCoupon(@Valid @RequestBody ApplyCouponRequest request) {
        return ApiResponse.ok(cartService.applyCoupon(SecurityUtils.requireUserId(), request.code()));
    }

    @DeleteMapping("/coupon")
    public ApiResponse<CartResponse> removeCoupon() {
        return ApiResponse.ok(cartService.removeCoupon(SecurityUtils.requireUserId()));
    }

    @PostMapping("/merge")
    public ApiResponse<CartResponse> merge(@Valid @RequestBody MergeCartRequest request) {
        return ApiResponse.ok(cartService.merge(SecurityUtils.requireUserId(), request));
    }
}
