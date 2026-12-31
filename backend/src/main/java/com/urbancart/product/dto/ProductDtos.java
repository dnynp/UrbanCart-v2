package com.urbancart.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ProductDtos {
    private ProductDtos() {
    }

    public record ColorDto(String name, String hex) {
    }

    public record SizeDto(String name, String hex) {
    }

    public record VariantDto(
            UUID id,
            String sku,
            String color,
            String colorHex,
            String size,
            BigDecimal price,
            BigDecimal compareAtPrice,
            int stock,
            boolean active
    ) {
    }

    public record ProductSummary(
            UUID id,
            String slug,
            String name,
            String tagline,
            String brand,
            String category,
            BigDecimal price,
            BigDecimal compareAtPrice,
            int discountPercent,
            String badge,
            BigDecimal rating,
            int reviewCount,
            int stock,
            boolean inStock,
            boolean featured,
            boolean newArrival,
            boolean active,
            List<String> images,
            List<ColorDto> colors,
            List<SizeDto> sizes,
            Instant createdAt
    ) {
    }

    public record ProductDetail(
            UUID id,
            String slug,
            String name,
            String tagline,
            String description,
            String brand,
            String category,
            BigDecimal price,
            BigDecimal compareAtPrice,
            int discountPercent,
            String badge,
            BigDecimal rating,
            int reviewCount,
            int stock,
            boolean inStock,
            boolean featured,
            boolean newArrival,
            boolean active,
            List<String> images,
            List<ColorDto> colors,
            List<SizeDto> sizes,
            List<String> features,
            Map<String, String> specs,
            List<VariantDto> variants,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record ProductRequest(
            @NotBlank @Size(max = 180) String name,
            @Size(max = 200) String slug,
            @Size(max = 240) String tagline,
            @NotBlank String description,
            @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal compareAtPrice,
            @Size(max = 32) String badge,
            Boolean featured,
            Boolean newArrival,
            Boolean active,
            @NotNull Long categoryId,
            @NotNull Long brandId,
            List<@Size(max = 500) String> images,
            List<@Size(max = 300) String> features,
            Map<String, @Size(max = 300) String> specs,
            @Valid List<VariantRequest> variants
    ) {
    }

    public record VariantRequest(
            UUID id,
            @Size(max = 60) String color,
            @Size(max = 9) String colorHex,
            @Size(max = 40) String size,
            @Size(max = 80) String sku,
            @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal priceOverride,
            @NotNull @Min(0) @Max(1000000) Integer stock,
            Boolean active
    ) {
    }

    public record ProductPage(List<ProductSummary> items, long totalElements, int totalPages, int page, int size) {
    }
}
