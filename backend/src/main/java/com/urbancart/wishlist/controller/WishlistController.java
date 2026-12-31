package com.urbancart.wishlist.controller;

import com.urbancart.cart.dto.CartDtos.CartResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.security.SecurityUtils;
import com.urbancart.wishlist.dto.WishlistDtos.*;
import com.urbancart.wishlist.service.WishlistService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wishlist")
@RequiredArgsConstructor
public class WishlistController {
    private final WishlistService wishlistService;

    @GetMapping
    public ApiResponse<WishlistResponse> get() {
        return ApiResponse.ok(wishlistService.get(SecurityUtils.requireUserId()));
    }

    @PostMapping
    public ApiResponse<WishlistResponse> add(@Valid @RequestBody AddWishlistRequest request) {
        return ApiResponse.ok(wishlistService.add(SecurityUtils.requireUserId(), request.productId()));
    }

    @DeleteMapping("/{productId}")
    public ApiResponse<WishlistResponse> remove(@PathVariable UUID productId) {
        return ApiResponse.ok(wishlistService.remove(SecurityUtils.requireUserId(), productId));
    }

    @PostMapping("/{productId}/move-to-cart")
    public ApiResponse<CartResponse> moveToCart(@PathVariable UUID productId,
                                                @Valid @RequestBody(required = false) MoveToCartRequest request) {
        return ApiResponse.ok(wishlistService.moveToCart(SecurityUtils.requireUserId(), productId, request));
    }
}
