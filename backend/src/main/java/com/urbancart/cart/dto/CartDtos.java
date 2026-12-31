package com.urbancart.cart.dto;

import com.urbancart.product.dto.ProductDtos.ProductSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public final class CartDtos {
    private CartDtos() {
    }

    public record AddToCartRequest(
            @NotNull UUID variantId,
            @Min(1) @Max(100) Integer quantity
    ) {
    }

    public record UpdateCartItemRequest(@NotNull @Min(1) @Max(100) Integer quantity) {
    }

    public record ApplyCouponRequest(@NotBlank @Size(max = 40) String code) {
    }

    public record MergeCartItem(@NotNull UUID variantId, @Min(1) @Max(100) Integer quantity) {
    }

    public record MergeCartRequest(@NotNull @Size(max = 100) List<@Valid MergeCartItem> items) {
    }

    public record CartItemResponse(
            UUID id, UUID variantId, UUID productId, String productSlug, String productName, String image,
            String color, String size, BigDecimal unitPrice, BigDecimal compareAtPrice, int quantity,
            BigDecimal lineTotal, int maxQuantity, int availableStock, boolean inStock, ProductSummary product
    ) {
    }

    public record CartResponse(
            List<CartItemResponse> items,
            String couponCode,
            String couponMessage,
            int itemCount,
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal shipping,
            BigDecimal tax,
            BigDecimal total,
            String shippingMethod,
            BigDecimal freeShippingRemaining,
            int freeShippingProgress
    ) {
    }
}
