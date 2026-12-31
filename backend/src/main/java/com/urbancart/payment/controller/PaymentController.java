package com.urbancart.payment.controller;

import com.urbancart.auth.dto.AuthDtos.MessageResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.payment.dto.PaymentDtos.*;
import com.urbancart.payment.service.PaymentService;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @PostMapping("/initiate")
    public ApiResponse<PaymentInitResponse> initiate(@Valid @RequestBody InitiatePaymentRequest request) {
        return ApiResponse.ok(paymentService.initiate(SecurityUtils.requireUserId(), request));
    }

    @PostMapping("/verify")
    public ApiResponse<PaymentStatusResponse> verify(@Valid @RequestBody VerifyPaymentRequest request) {
        return ApiResponse.ok(paymentService.verify(SecurityUtils.requireUserId(), request));
    }

    /** Sandbox-only: emulates the hosted provider completing a checkout attempt. */
    @PostMapping("/sandbox/simulate")
    public ApiResponse<PaymentStatusResponse> simulate(@Valid @RequestBody SandboxPaymentRequest request) {
        return ApiResponse.ok(paymentService.simulate(SecurityUtils.requireUserId(), request));
    }

    @GetMapping("/orders/{orderId}")
    public ApiResponse<PaymentStatusResponse> byOrder(@PathVariable UUID orderId) {
        return ApiResponse.ok(paymentService.getByOrder(SecurityUtils.requireUserId(), orderId));
    }

    @PostMapping("/webhook")
    public ApiResponse<MessageResponse> webhook(
            @RequestBody String rawPayload,
            @RequestHeader(value = "X-Razorpay-Signature", required = false) String razorpaySignature,
            @RequestHeader(value = "X-Webhook-Signature", required = false) String genericSignature,
            @RequestHeader(value = "X-Webhook-Id", required = false) String webhookId) {
        String signature = razorpaySignature != null ? razorpaySignature : genericSignature;
        return ApiResponse.ok(paymentService.handleWebhook(rawPayload, signature, webhookId));
    }
}
