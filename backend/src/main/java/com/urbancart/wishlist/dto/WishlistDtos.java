package com.urbancart.wishlist.dto;

import com.urbancart.product.dto.ProductDtos.ProductSummary;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class WishlistDtos {
    private WishlistDtos() {
    }

    public record AddWishlistRequest(@NotNull UUID productId) {
    }

    public record MoveToCartRequest(UUID variantId, @Min(1) @Max(100) Integer quantity) {
    }

    public record WishlistItemResponse(UUID id, ProductSummary product, Instant addedAt) {
    }

    public record WishlistResponse(List<WishlistItemResponse> items, int count) {
    }
}
