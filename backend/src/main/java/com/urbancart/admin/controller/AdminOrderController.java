package com.urbancart.admin.controller;

import com.urbancart.checkout.dto.CheckoutDtos.AdminOrderStatusRequest;
import com.urbancart.checkout.dto.CheckoutDtos.OrderResponse;
import com.urbancart.checkout.dto.CheckoutDtos.OrderSummaryResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {
    private final OrderService orderService;

    @GetMapping
    public ApiResponse<List<OrderSummaryResponse>> list(@RequestParam(required = false) String status,
                                                        @RequestParam(required = false) String search,
                                                        @RequestParam(defaultValue = "0") int page,
                                                        @RequestParam(defaultValue = "20") int size) {
        Page<OrderSummaryResponse> result = orderService.adminList(status, search, page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/{id}")
    public ApiResponse<OrderResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(orderService.adminGet(id));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<OrderResponse> updateStatus(@PathVariable UUID id,
                                                   @Valid @RequestBody AdminOrderStatusRequest request) {
        return ApiResponse.ok(orderService.adminUpdateStatus(id, request));
    }
}
