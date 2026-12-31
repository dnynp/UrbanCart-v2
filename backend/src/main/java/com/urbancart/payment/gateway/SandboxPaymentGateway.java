package com.urbancart.payment.gateway;

import com.urbancart.common.util.Hashing;
import com.urbancart.config.AppProperties;
import com.urbancart.payment.entity.Payment;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * Razorpay-compatible sandbox provider used for local development and tests.
 * It emulates hosted checkout callbacks and signed webhooks without moving real
 * money, and uses Razorpay's signature scheme: HMAC-SHA256 of
 * {@code order_id|payment_id} with the key secret, and HMAC-SHA256 of the raw
 * webhook body with the webhook secret.
 *
 * The key secret never leaves the server: the browser receives only a
 * providerOrderId and the checkout mode. For sandbox demos the server exposes a
 * dedicated simulation endpoint which plays the role of the hosted provider and
 * produces signatures using this secret.
 */
@Component
@RequiredArgsConstructor
public class SandboxPaymentGateway implements PaymentGateway {
    private final AppProperties properties;

    @PostConstruct
    void validate() {
        AppProperties.Payment.Sandbox sandbox = properties.getPayment().getSandbox();
        if (isBlank(sandbox.getKeySecret()) || isBlank(sandbox.getWebhookSecret()) || isBlank(sandbox.getKeyId())) {
            throw new IllegalStateException(
                    "RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and RAZORPAY_WEBHOOK_SECRET must be configured.");
        }
    }

    @Override
    public String provider() {
        return "razorpay";
    }

    @Override
    public String createOrder(String receipt, BigDecimal amount, String currency) {
        return "order_" + UUID.randomUUID().toString().replace("-", "");
    }

    @Override
    public boolean verifyPaymentSignature(String providerOrderId, String providerPaymentId, String signature) {
        if (isBlank(providerOrderId) || isBlank(providerPaymentId) || isBlank(signature)) return false;
        String expected = signPayment(providerOrderId, providerPaymentId);
        return Hashing.constantTimeEquals(expected, signature.trim().toLowerCase());
    }

    @Override
    public boolean verifyWebhookSignature(String rawPayload, String signature) {
        if (isBlank(rawPayload) || isBlank(signature)) return false;
        String expected = Hashing.hmacSha256Hex(properties.getPayment().getSandbox().getWebhookSecret(), rawPayload);
        return Hashing.constantTimeEquals(expected, signature.trim().toLowerCase());
    }

    @Override
    public RefundResult refund(Payment payment, BigDecimal amount, String idempotencyKey) {
        if (payment.getProviderPaymentId() == null) {
            return new RefundResult(null, false, "Payment was never captured.");
        }
        if (amount.signum() <= 0) {
            return new RefundResult(null, false, "Refund amount must be positive.");
        }
        return new RefundResult("rfnd_" + UUID.randomUUID().toString().replace("-", ""), true, "Refund accepted by Razorpay sandbox");
    }

    /** Emulates a hosted checkout attempt; called only by the sandbox simulation endpoint. */
    public SandboxPayment simulatePayment(String providerOrderId, BigDecimal amount, boolean success) {
        if (success) {
            String paymentId = "pay_" + UUID.randomUUID().toString().replace("-", "");
            return new SandboxPayment(paymentId, signPayment(providerOrderId, paymentId), true);
        }
        return new SandboxPayment("pay_failed_" + UUID.randomUUID().toString().replace("-", ""), null, false);
    }

    public String keyId() {
        return properties.getPayment().getSandbox().getKeyId();
    }

    private String signPayment(String providerOrderId, String providerPaymentId) {
        String payload = providerOrderId + "|" + providerPaymentId;
        return Hashing.hmacSha256Hex(properties.getPayment().getSandbox().getKeySecret(), payload);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record SandboxPayment(String providerPaymentId, String signature, boolean success) {
    }
}
