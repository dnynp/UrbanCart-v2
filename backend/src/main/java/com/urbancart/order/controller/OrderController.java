package com.urbancart.order.controller;

import com.urbancart.checkout.dto.CheckoutDtos.OrderResponse;
import com.urbancart.checkout.dto.CheckoutDtos.OrderSummaryResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.order.service.OrderService;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService orderService;

    @GetMapping
    public ApiResponse<List<OrderSummaryResponse>> list(@RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "10") int size) {
        Page<OrderSummaryResponse> result = orderService.pageForUser(SecurityUtils.requireUserId(), page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(orderService.getForUser(SecurityUtils.requireUserId(), id));
    }

    @PostMapping("/{id}/cancel")
    public ApiResponse<OrderResponse> cancel(@PathVariable UUID id) {
        return ApiResponse.ok(orderService.cancelByUser(SecurityUtils.requireUserId(), id));
    }

    @PostMapping("/{id}/return")
    public ApiResponse<OrderResponse> requestReturn(@PathVariable UUID id,
                                                    @RequestBody(required = false) ReturnRequest request) {
        return ApiResponse.ok(orderService.requestReturn(SecurityUtils.requireUserId(), id,
                request == null ? null : request.reason()));
    }

    public record ReturnRequest(@Size(max = 400) String reason) {
    }
}
