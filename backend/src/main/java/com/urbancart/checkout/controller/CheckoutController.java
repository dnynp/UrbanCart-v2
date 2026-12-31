package com.urbancart.checkout.controller;

import com.urbancart.checkout.dto.CheckoutDtos.*;
import com.urbancart.checkout.service.CheckoutService;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.order.service.OrderService;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/checkout")
@RequiredArgsConstructor
public class CheckoutController {
    private final CheckoutService checkoutService;
    private final OrderService orderService;

    @PostMapping("/summary")
    public ApiResponse<CheckoutSummaryResponse> summary(@Valid @RequestBody(required = false) CheckoutSummaryRequest request) {
        CheckoutSummaryRequest safe = request == null ? new CheckoutSummaryRequest(null, null, null) : request;
        return ApiResponse.ok(checkoutService.summary(SecurityUtils.requireUserId(), safe));
    }

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<OrderResponse>> placeOrder(
            @Valid @RequestBody CheckoutRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        CheckoutResponse created = checkoutService.placeOrder(SecurityUtils.requireUserId(), request, idempotencyKey);
        OrderResponse order = orderService.getForUser(SecurityUtils.requireUserId(), created.orderId());
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(order));
    }
}
