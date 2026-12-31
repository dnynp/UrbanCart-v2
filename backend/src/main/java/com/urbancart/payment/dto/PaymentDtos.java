package com.urbancart.payment.dto;

import com.urbancart.payment.entity.Payment;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class PaymentDtos {
    private PaymentDtos() {
    }

    public record InitiatePaymentRequest(
            @NotNull UUID orderId,
            @Size(max = 100) String idempotencyKey
    ) {
    }

    public record VerifyPaymentRequest(
            @NotBlank @Size(max = 120) String providerOrderId,
            @NotBlank @Size(max = 120) String providerPaymentId,
            @NotBlank @Size(max = 128) String signature
    ) {
    }

    public record SandboxPaymentRequest(
            @NotBlank @Size(max = 120) String providerOrderId,
            @NotBlank @Pattern(regexp = "(?i)^(SUCCESS|FAILURE)$", message = "Outcome must be SUCCESS or FAILURE") String outcome
    ) {
    }

    public record PaymentInitResponse(
            UUID paymentId, String provider, String providerOrderId, BigDecimal amount, String currency,
            String keyId, String mode, String status, String receipt
    ) {
    }

    public record PaymentStatusResponse(
            UUID id, UUID orderId, String orderNumber, String orderStatus, String paymentStatus,
            String provider, String providerOrderId, String providerPaymentId, String status, BigDecimal amount,
            String currency, String failureReason, BigDecimal refundedAmount, boolean signatureVerified,
            Instant createdAt, Instant updatedAt
    ) {
        public static PaymentStatusResponse from(Payment payment, String orderNumber, String orderStatus, String orderPaymentStatus) {
            return new PaymentStatusResponse(payment.getId(), payment.getOrder().getId(), orderNumber, orderStatus,
                    orderPaymentStatus, payment.getProvider(), payment.getProviderOrderId(), payment.getProviderPaymentId(),
                    payment.getStatus().name(), payment.getAmount(), payment.getCurrency(), payment.getFailureReason(),
                    payment.getRefundedAmount(), payment.isSignatureVerified(), payment.getCreatedAt(), payment.getUpdatedAt());
        }
    }
}
