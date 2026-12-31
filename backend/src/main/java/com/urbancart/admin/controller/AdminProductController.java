package com.urbancart.admin.controller;

import com.urbancart.admin.dto.AdminDtos.InventoryAdjustRequest;
import com.urbancart.admin.dto.AdminDtos.InventoryItemResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.inventory.service.InventoryService;
import com.urbancart.product.dto.ProductDtos.*;
import com.urbancart.product.service.ProductAdminService;
import com.urbancart.product.service.ProductService.ProductQuery;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminProductController {
    private final ProductAdminService productAdminService;
    private final InventoryService inventoryService;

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
            @RequestParam(required = false, defaultValue = "newest") String sort,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "20") int size) {
        Page<ProductSummary> result = productAdminService.search(new ProductQuery(search, category, brand,
                minPrice, maxPrice, minRating, inStock, featured, newArrival, sort, page, size));
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/products/{id}")
    public ApiResponse<ProductDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(productAdminService.get(id));
    }

    @PostMapping("/products")
    public ResponseEntity<ApiResponse<ProductDetail>> create(@Valid @RequestBody ProductRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(productAdminService.create(request)));
    }

    @PutMapping("/products/{id}")
    public ApiResponse<ProductDetail> update(@PathVariable UUID id, @Valid @RequestBody ProductRequest request) {
        return ApiResponse.ok(productAdminService.update(id, request));
    }

    @DeleteMapping("/products/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        productAdminService.delete(id);
        return ApiResponse.ok();
    }

    @GetMapping("/inventory")
    public ApiResponse<List<InventoryItemResponse>> inventory(@RequestParam(defaultValue = "false") boolean lowStockOnly,
                                                              @RequestParam(defaultValue = "0") int page,
                                                              @RequestParam(defaultValue = "20") int size) {
        Page<InventoryItemResponse> result = inventoryService.list(lowStockOnly, page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @PutMapping("/inventory/{variantId}")
    public ApiResponse<InventoryItemResponse> setStock(@PathVariable UUID variantId,
                                                       @Valid @RequestBody InventoryAdjustRequest request) {
        return ApiResponse.ok(inventoryService.setStock(variantId, request.quantity()));
    }
}
