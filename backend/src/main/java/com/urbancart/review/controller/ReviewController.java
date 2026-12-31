package com.urbancart.review.controller;

import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.product.service.ProductService;
import com.urbancart.review.dto.ReviewDtos.ReviewRequest;
import com.urbancart.review.dto.ReviewDtos.ReviewResponse;
import com.urbancart.review.service.ReviewService;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class ReviewController {
    private final ReviewService reviewService;
    private final ProductService productService;

    @GetMapping("/products/{productId}/reviews")
    public ApiResponse<List<ReviewResponse>> list(@PathVariable UUID productId,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "10") int size) {
        // Ensures the product exists and is public before exposing reviews.
        productService.getPublic(productId.toString());
        Page<ReviewResponse> result = reviewService.listApproved(productId, page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @PostMapping("/products/{productId}/reviews")
    public ResponseEntity<ApiResponse<ReviewResponse>> create(@PathVariable UUID productId,
                                                              @Valid @RequestBody ReviewRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(reviewService.create(SecurityUtils.requireUserId(), productId, request)));
    }

    @PutMapping("/reviews/{id}")
    public ApiResponse<ReviewResponse> update(@PathVariable UUID id, @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok(reviewService.update(SecurityUtils.requireUserId(), id, request));
    }

    @DeleteMapping("/reviews/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        reviewService.deleteOwn(SecurityUtils.requireUserId(), id);
        return ApiResponse.ok();
    }
}
