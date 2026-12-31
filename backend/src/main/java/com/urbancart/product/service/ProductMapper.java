package com.urbancart.product.service;

import com.urbancart.product.dto.ProductDtos.*;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;


import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class ProductMapper {

    public ProductSummary toSummary(Product product) {
        int stock = stockOf(product);
        return new ProductSummary(
                product.getId(), product.getSlug(), product.getName(), product.getTagline(),
                product.getBrand().getName(), product.getCategory().getName(),
                product.getPrice(), product.getCompareAtPrice(), discountPercent(product),
                product.getBadge(), product.getRating(), product.getReviewCount(), stock, stock > 0,
                product.isFeatured(), product.isNewArrival(), product.isActive(),
                images(product), colors(product), sizes(product), product.getCreatedAt());
    }

    public ProductDetail toDetail(Product product) {
        int stock = stockOf(product);
        return new ProductDetail(
                product.getId(), product.getSlug(), product.getName(), product.getTagline(),
                product.getDescription(), product.getBrand().getName(), product.getCategory().getName(),
                product.getPrice(), product.getCompareAtPrice(), discountPercent(product),
                product.getBadge(), product.getRating(), product.getReviewCount(), stock, stock > 0,
                product.isFeatured(), product.isNewArrival(), product.isActive(),
                images(product), colors(product), sizes(product),
                product.getFeatures() == null ? List.of() : List.copyOf(product.getFeatures()),
                product.getSpecs() == null ? java.util.Map.of() : product.getSpecs(),
                variants(product), product.getCreatedAt(), product.getUpdatedAt());
    }

    public List<VariantDto> variants(Product product) {
        List<VariantDto> result = new ArrayList<>();
        for (ProductVariant variant : product.getVariants()) {
            int available = variant.getInventory() == null ? 0 : variant.getInventory().available();
            result.add(new VariantDto(
                    variant.getId(), variant.getSku(), variant.getColor(), variant.getColorHex(),
                    variant.getSize(), variant.effectivePrice(product.getPrice()), product.getCompareAtPrice(),
                    available, variant.isActive()));
        }
        return result;
    }

    public int stockOf(Product product) {
        return product.getVariants().stream()
                .filter(ProductVariant::isActive)
                .mapToInt(v -> v.getInventory() == null ? 0 : v.getInventory().available())
                .sum();
    }

    public List<String> images(Product product) {
        return product.getImages().stream().map(image -> image.getUrl()).toList();
    }

    public List<ColorDto> colors(Product product) {
        Set<ColorDto> colors = new LinkedHashSet<>();
        for (ProductVariant variant : product.getVariants()) {
            if (variant.isActive() && variant.getColor() != null && !variant.getColor().isBlank()) {
                colors.add(new ColorDto(variant.getColor(), variant.getColorHex()));
            }
        }
        return List.copyOf(colors);
    }

    public List<SizeDto> sizes(Product product) {
        Set<SizeDto> sizes = new LinkedHashSet<>();
        for (ProductVariant variant : product.getVariants()) {
            if (variant.isActive() && variant.getSize() != null && !variant.getSize().isBlank()) {
                sizes.add(new SizeDto(variant.getSize(), null));
            }
        }
        return List.copyOf(sizes);
    }

    private int discountPercent(Product product) {
        if (product.getCompareAtPrice() == null || product.getCompareAtPrice().compareTo(product.getPrice()) <= 0) {
            return 0;
        }
        BigDecimal diff = product.getCompareAtPrice().subtract(product.getPrice());
        return diff.multiply(BigDecimal.valueOf(100))
                .divide(product.getCompareAtPrice(), 0, RoundingMode.HALF_UP).intValue();
    }
}
