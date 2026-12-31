package com.urbancart.product.controller;

import com.urbancart.brand.dto.BrandDtos.BrandResponse;
import com.urbancart.brand.service.BrandService;
import com.urbancart.category.dto.CategoryDtos.CategoryResponse;
import com.urbancart.category.service.CategoryService;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.product.dto.ProductDtos.ProductDetail;
import com.urbancart.product.dto.ProductDtos.ProductSummary;
import com.urbancart.product.entity.Product;
import com.urbancart.product.service.ProductService;
import com.urbancart.product.service.ProductService.ProductQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ProductController {
    private final ProductService productService;
    private final CategoryService categoryService;
    private final BrandService brandService;

    @GetMapping("/products")
    public ApiResponse<List<ProductSummary>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String brand,
            @RequestParam(required = false) BigDecimal minPrice,
            @RequestParam(required = false) BigDecimal maxPrice,
            @RequestParam(required = false) BigDecimal minRating,
            @RequestParam(required = false) Boolean inStock,
            @RequestParam(required = false) Boolean featured,
            @RequestParam(required = false) Boolean newArrival,
            @RequestParam(required = false, defaultValue = "featured") String sort,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "12") int size) {
        validateRange(minPrice, maxPrice, minRating, page, size);
        Page<ProductSummary> result = productService.search(new ProductQuery(
                search, category, brand, minPrice, maxPrice, minRating, inStock, featured, newArrival, sort,
                page, Math.min(size, 60)));
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/products/{idOrSlug}")
    public ApiResponse<ProductDetail> get(@PathVariable String idOrSlug) {
        return ApiResponse.ok(productService.getPublic(idOrSlug));
    }

    @GetMapping("/categories")
    public ApiResponse<List<CategoryResponse>> categories() {
        return ApiResponse.ok(categoryService.list());
    }

    @GetMapping("/brands")
    public ApiResponse<List<BrandResponse>> brands() {
        return ApiResponse.ok(brandService.list());
    }

    @GetMapping("/shipping-methods")
    public ApiResponse<List<ShippingMethod>> shippingMethods() {
        return ApiResponse.ok(List.of(
                new ShippingMethod("standard", "Standard delivery", "4-6 business days", new BigDecimal("12.00")),
                new ShippingMethod("express", "Express delivery", "2-3 business days", new BigDecimal("24.00"))));
    }

    private void validateRange(BigDecimal minPrice, BigDecimal maxPrice, BigDecimal minRating, int page, int size) {
        if (minPrice != null && minPrice.signum() < 0 || maxPrice != null && maxPrice.signum() < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Prices must not be negative.");
        }
        if (minPrice != null && maxPrice != null && minPrice.compareTo(maxPrice) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Minimum price cannot exceed maximum price.");
        }
        if (minRating != null && (minRating.signum() < 0 || minRating.compareTo(BigDecimal.valueOf(5)) > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rating filter must be between 0 and 5.");
        }
        if (page < 0 || size < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page must be >= 0 and size must be >= 1.");
        }
    }

    public record ShippingMethod(String id, String name, String description, BigDecimal price) {
    }
}
