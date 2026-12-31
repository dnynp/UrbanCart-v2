package com.urbancart.payment.gateway;

import com.urbancart.common.util.Hashing;
import com.urbancart.config.AppProperties;
import com.urbancart.payment.entity.Payment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SandboxPaymentGatewayTest {

    private AppProperties properties;
    private SandboxPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        properties = new AppProperties();
        AppProperties.Payment.Sandbox sandbox = properties.getPayment().getSandbox();
        sandbox.setKeyId("vy_test_key");
        sandbox.setKeySecret("sandbox-key-secret-value");
        sandbox.setWebhookSecret("sandbox-webhook-secret-value");
        gateway = new SandboxPaymentGateway(properties);
        gateway.validate();
    }

    @Test
    void validateFailsWhenSecretsAreMissing() {
        AppProperties empty = new AppProperties();
        SandboxPaymentGateway invalid = new SandboxPaymentGateway(empty);

        assertThatThrownBy(invalid::validate)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("RAZORPAY_KEY_ID");
    }

    @Test
    void webhookSignatureIsVerifiedWithTheSharedSecret() {
        String payload = "{\"event\":\"payment.captured\",\"amount\":349.00}";
        String signature = Hashing.hmacSha256Hex("sandbox-webhook-secret-value", payload);

        assertThat(gateway.verifyWebhookSignature(payload, signature)).isTrue();
        assertThat(gateway.verifyWebhookSignature(payload, signature.toUpperCase())).isTrue();
        assertThat(gateway.verifyWebhookSignature(payload + " ", signature)).isFalse();
        assertThat(gateway.verifyWebhookSignature(payload, "deadbeef")).isFalse();
    }

    @Test
    void webhookSignatureRejectsBlankInput() {
        assertThat(gateway.verifyWebhookSignature("", "abc")).isFalse();
        assertThat(gateway.verifyWebhookSignature("{}", "")).isFalse();
        assertThat(gateway.verifyWebhookSignature(null, null)).isFalse();
    }

    @Test
    void simulatedSuccessfulPaymentProducesAVerifiableSignature() {
        String providerOrderId = gateway.createOrder("receipt", new BigDecimal("10.00"), "USD");
        assertThat(providerOrderId).startsWith("order_");

        SandboxPaymentGateway.SandboxPayment payment =
                gateway.simulatePayment(providerOrderId, new BigDecimal("10.00"), true);

        assertThat(payment.success()).isTrue();
        assertThat(payment.providerPaymentId()).startsWith("pay_");
        assertThat(gateway.verifyPaymentSignature(
                providerOrderId, payment.providerPaymentId(), payment.signature())).isTrue();
        assertThat(gateway.verifyPaymentSignature(
                providerOrderId, "pay_other", payment.signature())).isFalse();
    }

    @Test
    void simulatedFailedPaymentHasNoSignature() {
        SandboxPaymentGateway.SandboxPayment payment =
                gateway.simulatePayment("order_x", new BigDecimal("10.00"), false);

        assertThat(payment.success()).isFalse();
        assertThat(payment.signature()).isNull();
        assertThat(gateway.verifyPaymentSignature("order_x", payment.providerPaymentId(), null))
                .isFalse();
    }

    @Test
    void refundRequiresACapturedPaymentAndPositiveAmount() {
        Payment payment = new Payment();
        assertThat(gateway.refund(payment, new BigDecimal("5"), null).succeeded()).isFalse();

        payment.setProviderPaymentId("pay_1");
        assertThat(gateway.refund(payment, BigDecimal.ZERO, null).succeeded()).isFalse();

        PaymentGateway.RefundResult result = gateway.refund(payment, new BigDecimal("5"), "key-1");
        assertThat(result.succeeded()).isTrue();
        assertThat(result.refundId()).startsWith("rfnd_");
    }
}
