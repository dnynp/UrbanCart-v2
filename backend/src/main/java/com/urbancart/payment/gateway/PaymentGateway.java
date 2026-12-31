package com.urbancart.payment.gateway;

import com.urbancart.payment.entity.Payment;

import java.math.BigDecimal;

/**
 * Pluggable payment provider boundary. The rest of the application only ever
 * depends on this contract; adding a real provider means adding an implementation
 * and selecting it with app.payment.provider.
 */
public interface PaymentGateway {
    String provider();

    /** Creates a provider-side order/intent and returns its identifier. */
    String createOrder(String receipt, BigDecimal amount, String currency);

    /** Verifies the checkout callback signature using a server-held secret. */
    boolean verifyPaymentSignature(String providerOrderId, String providerPaymentId, String signature);

    /** Verifies a raw webhook payload signature using a server-held secret. */
    boolean verifyWebhookSignature(String rawPayload, String signature);

    /** Refunds a captured payment. Must be idempotent for a given idempotency key. */
    RefundResult refund(Payment payment, BigDecimal amount, String idempotencyKey);

    record RefundResult(String refundId, boolean succeeded, String message) {
    }
}
