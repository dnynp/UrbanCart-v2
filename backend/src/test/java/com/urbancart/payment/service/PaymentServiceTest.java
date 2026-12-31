package com.urbancart.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.urbancart.auth.dto.AuthDtos.MessageResponse;
import com.urbancart.common.exception.ApiException;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.exception.UnauthorizedException;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.common.util.Hashing;
import com.urbancart.config.AppProperties;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.payment.dto.PaymentDtos.*;
import com.urbancart.payment.entity.Payment;
import com.urbancart.payment.entity.WebhookEvent;
import com.urbancart.payment.gateway.SandboxPaymentGateway;
import com.urbancart.payment.gateway.SandboxPaymentGateway.SandboxPayment;
import com.urbancart.payment.repository.PaymentRepository;
import com.urbancart.payment.repository.WebhookEventRepository;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private WebhookEventRepository webhookEventRepository;
    @Mock
    private InventoryRepository inventoryRepository;
    @Mock
    private CouponRepository couponRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private SandboxPaymentGateway sandboxGateway;

    private PaymentService service;
    private UUID ownerId;
    private CustomerOrder order;
    private Payment payment;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        service = new PaymentService(paymentRepository, orderRepository, webhookEventRepository,
                inventoryRepository, couponRepository, outboxEventRepository,
                sandboxGateway, sandboxGateway, properties, new ObjectMapper());
        ReflectionTestUtils.setField(service, "pendingPaymentTimeout", Duration.ofMinutes(30));

        lenient().when(sandboxGateway.provider()).thenReturn("razorpay");
        lenient().when(sandboxGateway.keyId()).thenReturn("vy_sandbox_key");
        lenient().when(sandboxGateway.verifyWebhookSignature(anyString(), anyString())).thenReturn(true);
        lenient().when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(orderRepository.save(any(CustomerOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(webhookEventRepository.save(any(WebhookEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(inv -> inv.getArgument(0));

        ownerId = UUID.randomUUID();
        order = newOrder(CustomerOrder.Status.PENDING_PAYMENT, CustomerOrder.PaymentStatus.PENDING, "100.00");
        payment = newPayment(order, Payment.Status.PENDING, "100.00");
    }

    // ---------- handleWebhook ----------

    @Test
    void webhookRejectsInvalidSignatureBeforeParsing() {
        String payload = "{\"id\":\"evt_1\"}";
        when(sandboxGateway.verifyWebhookSignature(payload, "sig")).thenReturn(false);

        Throwable thrown = catchThrowable(() -> service.handleWebhook(payload, "sig", null));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_WEBHOOK_SIGNATURE");
        verifyNoInteractions(webhookEventRepository, paymentRepository, orderRepository);
    }

    @Test
    void webhookRejectsMalformedJson() {
        Throwable thrown = catchThrowable(() -> service.handleWebhook("not-json", "sig", null));

        assertThat(thrown).isInstanceOf(BadRequestException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_WEBHOOK_PAYLOAD");
        verify(webhookEventRepository, never()).save(any());
    }

    @Test
    void webhookDeduplicatesByProviderAndEventId() {
        String payload = "{\"id\":\"evt_dup\",\"event\":\"payment.captured\"}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_dup")).thenReturn(true);

        MessageResponse response = service.handleWebhook(payload, "sig", null);

        assertThat(response.message()).isEqualTo("Webhook already processed.");
        verify(webhookEventRepository, never()).save(any());
        verifyNoInteractions(paymentRepository);
        verifyNoInteractions(orderRepository);
    }

    @Test
    void webhookUsesHeaderAsEventIdFallbackAndStoresEvent() {
        String payload = "{\"event\":\"ping\"}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "hdr-1")).thenReturn(false);

        MessageResponse response = service.handleWebhook(payload, "sig", "hdr-1");

        assertThat(response.message()).isEqualTo("Webhook processed.");
        ArgumentCaptor<WebhookEvent> captor = ArgumentCaptor.forClass(WebhookEvent.class);
        verify(webhookEventRepository).save(captor.capture());
        WebhookEvent event = captor.getValue();
        assertThat(event.getProvider()).isEqualTo("razorpay");
        assertThat(event.getEventId()).isEqualTo("hdr-1");
        assertThat(event.getEventType()).isEqualTo("ping");
        assertThat(event.getPayloadHash()).isEqualTo(Hashing.sha256Hex(payload));
    }

    @Test
    void webhookComputesPayloadHashWhenNoEventIdOrHeader() {
        String payload = "{\"event\":\"ping\"}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", Hashing.sha256Hex(payload)))
                .thenReturn(false);

        service.handleWebhook(payload, "sig", null);

        ArgumentCaptor<WebhookEvent> captor = ArgumentCaptor.forClass(WebhookEvent.class);
        verify(webhookEventRepository).save(captor.capture());
        assertThat(captor.getValue().getEventId()).isEqualTo(Hashing.sha256Hex(payload));
    }

    @Test
    void webhookCapturedEventMarksPaymentAndOrderPaid() {
        String payload = capturedPayload("evt_cap", "po_1", "pay_1", "100.00");
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_cap")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(payment));

        MessageResponse response = service.handleWebhook(payload, "sig", null);

        assertThat(response.message()).isEqualTo("Webhook processed.");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        assertThat(payment.getProviderPaymentId()).isEqualTo("pay_1");
        assertThat(payment.isSignatureVerified()).isTrue();
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.PAID);
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.PAID);
        assertThat(order.getPaidAt()).isNotNull();
        verify(paymentRepository).save(payment);
        verify(orderRepository).save(order);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("ORDER_PAID");
        assertThat(outbox.getValue().getAggregateId()).isEqualTo(order.getId());
    }

    @Test
    void webhookCapturedEventRejectsAmountMismatch() {
        String payload = capturedPayload("evt_bad_amount", "po_1", "pay_1", "99.99");
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_bad_amount")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        Throwable thrown = catchThrowable(() -> service.handleWebhook(payload, "sig", null));

        assertThat(thrown).isInstanceOf(BadRequestException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("AMOUNT_MISMATCH");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.PENDING);
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void webhookCapturedEventIgnoresMissingAmountField() {
        // Some provider payloads omit the amount on subsequent events; only a present numeric amount is compared.
        String payload = "{\"id\":\"evt_no_amount\",\"event\":\"payment.captured\","
                + "\"data\":{\"payment\":{\"entity\":{\"id\":\"pay_1\",\"order_id\":\"po_1\"}}}}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_no_amount")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(payment));

        service.handleWebhook(payload, "sig", null);

        assertThat(payment.getStatus()).isEqualTo(Payment.Status.CAPTURED);
    }

    @Test
    void webhookFailedEventMarksPaymentFailedAndOrderPaymentFailed() {
        String payload = "{\"id\":\"evt_fail\",\"event\":\"payment.failed\","
                + "\"data\":{\"payment\":{\"entity\":{\"id\":\"pay_f\",\"order_id\":\"po_1\","
                + "\"error_description\":\"Card declined\"}}}}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_fail")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        MessageResponse response = service.handleWebhook(payload, "sig", null);

        assertThat(response.message()).isEqualTo("Webhook processed.");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo("Card declined");
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.FAILED);
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.PENDING_PAYMENT);
        verify(paymentRepository).save(payment);
        verify(orderRepository).save(order);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("PAYMENT_FAILED");
    }

    @Test
    void webhookFailedEventTruncatesLongReasonAndIgnoresAlreadyCapturedPayment() {
        String longReason = "x".repeat(500);
        String payload = "{\"id\":\"evt_fail_long\",\"event\":\"payment.failed\","
                + "\"data\":{\"payment\":{\"entity\":{\"order_id\":\"po_1\",\"error_description\":\""
                + longReason + "\"}}}}";
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_fail_long")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        service.handleWebhook(payload, "sig", null);
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(payment.getFailureReason()).hasSize(240);

        Payment alreadyCaptured = newPayment(order, Payment.Status.CAPTURED, "100.00");
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_fail_cap")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(alreadyCaptured));
        String second = "{\"id\":\"evt_fail_cap\",\"event\":\"payment.failed\","
                + "\"data\":{\"payment\":{\"entity\":{\"order_id\":\"po_1\"}}}}";

        service.handleWebhook(second, "sig", null);

        assertThat(alreadyCaptured.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        verify(paymentRepository, never()).save(alreadyCaptured);
    }

    @Test
    void webhookForUnknownPaymentIsProcessedButChangesNothing() {
        String payload = capturedPayload("evt_unknown", "po_missing", "pay_1", "100.00");
        when(webhookEventRepository.existsByProviderAndEventId("razorpay", "evt_unknown")).thenReturn(false);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_missing")).thenReturn(Optional.empty());

        MessageResponse response = service.handleWebhook(payload, "sig", null);

        assertThat(response.message()).isEqualTo("Webhook processed.");
        verify(webhookEventRepository).save(any(WebhookEvent.class));
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    // ---------- apply success paths (through verify/simulate) ----------

    @Test
    void verifyCapturesAndConfirmsInventoryAndSupersedesPendingPayments() {
        OrderItem item = orderItem(UUID.randomUUID(), 2);
        order.getItems().add(item);
        Payment other = newPayment(order, Payment.Status.PENDING, "100.00");

        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(inventoryRepository.confirmReserved(item.getVariant().getId(), 2)).thenReturn(1);
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()))
                .thenReturn(List.of(payment, other));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentStatusResponse response = service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "good-sig"));

        assertThat(response.status()).isEqualTo("CAPTURED");
        assertThat(response.orderStatus()).isEqualTo("PAID");
        assertThat(response.paymentStatus()).isEqualTo("PAID");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        assertThat(payment.isSignatureVerified()).isTrue();
        assertThat(other.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(other.getFailureReason()).contains("Superseded");
        verify(inventoryRepository).confirmReserved(item.getVariant().getId(), 2);
        verify(paymentRepository).save(other);
    }

    @Test
    void captureFailsWhenInventoryConfirmationFails() {
        OrderItem item = orderItem(UUID.randomUUID(), 2);
        order.getItems().add(item);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(inventoryRepository.confirmReserved(item.getVariant().getId(), 2)).thenReturn(0);

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "good-sig")));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVENTORY_CONFIRM_FAILED");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.PENDING);
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void captureFailsWhenPaymentAmountDoesNotMatchOrderTotal() {
        payment.setAmount(new BigDecimal("90.00"));
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "good-sig")));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("AMOUNT_MISMATCH");
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void captureFailsWhenOrderIsNoLongerPayable() {
        order.setStatus(CustomerOrder.Status.CANCELLED);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "good-sig")));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ORDER_NOT_PAYABLE");
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void captureReplayForAlreadyPaidOrderMarksPendingPaymentCapturedWithoutDuplicateOutbox() {
        order.setStatus(CustomerOrder.Status.PAID);
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PAID);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        service.verify(ownerId, new VerifyPaymentRequest("po_1", "pay_1", "good-sig"));

        assertThat(payment.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        assertThat(payment.getProviderPaymentId()).isEqualTo("pay_1");
        verify(paymentRepository).save(payment);
        verify(orderRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void captureReplayForAlreadyCapturedPaymentDoesNothing() {
        order.setStatus(CustomerOrder.Status.PAID);
        payment.setStatus(Payment.Status.CAPTURED);
        payment.setProviderPaymentId("pay_original");
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_2", "sig")).thenReturn(true);

        service.verify(ownerId, new VerifyPaymentRequest("po_1", "pay_2", "sig"));

        assertThat(payment.getProviderPaymentId()).isEqualTo("pay_original");
        verify(paymentRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    // ---------- verify ----------

    @Test
    void verifyRejectsUnknownPayment() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_x")).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_x", "pay_x", "sig")));

        assertThat(thrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    void verifyRejectsPaymentOwnedByAnotherUser() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        Throwable thrown = catchThrowable(() -> service.verify(UUID.randomUUID(),
                new VerifyPaymentRequest("po_1", "pay_1", "sig")));

        assertThat(thrown).isInstanceOf(NotFoundException.class);
        verify(sandboxGateway, never()).verifyPaymentSignature(anyString(), anyString(), anyString());
    }

    @Test
    void verifyRejectsInvalidSignature() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "bad")).thenReturn(false);

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "bad")));

        assertThat(thrown).isInstanceOf(BadRequestException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("PAYMENT_SIGNATURE_INVALID");
        verify(orderRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void verifyRejectsFailedAttempt() {
        payment.setStatus(Payment.Status.FAILED);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        Throwable thrown = catchThrowable(() -> service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "sig")));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("PAYMENT_FAILED");
        verify(sandboxGateway, never()).verifyPaymentSignature(anyString(), anyString(), anyString());
    }

    @Test
    void verifyReturnsStatusWithoutRevalidatingAlreadyCapturedPayment() {
        payment.setStatus(Payment.Status.CAPTURED);
        payment.setProviderPaymentId("pay_1");
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));

        PaymentStatusResponse response = service.verify(ownerId,
                new VerifyPaymentRequest("po_1", "pay_1", "ignored"));

        assertThat(response.status()).isEqualTo("CAPTURED");
        assertThat(response.providerPaymentId()).isEqualTo("pay_1");
        verify(sandboxGateway, never()).verifyPaymentSignature(anyString(), anyString(), anyString());
    }

    // ---------- simulate ----------

    @Test
    void simulateRejectsNonSandboxProvider() {
        when(sandboxGateway.provider()).thenReturn("stripe");

        Throwable thrown = catchThrowable(() -> service.simulate(ownerId,
                new SandboxPaymentRequest("po_1", "SUCCESS")));

        assertThat(thrown).isInstanceOf(BadRequestException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("SANDBOX_DISABLED");
        verifyNoInteractions(paymentRepository);
    }

    @Test
    void simulateRejectsUnknownPaymentAndWrongOwner() {
        when(paymentRepository.findByProviderOrderIdForUpdate("missing")).thenReturn(Optional.empty());
        Throwable missing = catchThrowable(() -> service.simulate(ownerId,
                new SandboxPaymentRequest("missing", "SUCCESS")));
        assertThat(missing).isInstanceOf(NotFoundException.class);

        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        Throwable owner = catchThrowable(() -> service.simulate(UUID.randomUUID(),
                new SandboxPaymentRequest("po_1", "SUCCESS")));
        assertThat(owner).isInstanceOf(NotFoundException.class);
    }

    @Test
    void simulateReturnsExistingStatusForCapturedOrFailedPayment() {
        payment.setStatus(Payment.Status.CAPTURED);
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        assertThat(service.simulate(ownerId, new SandboxPaymentRequest("po_1", "SUCCESS")).status())
                .isEqualTo("CAPTURED");

        payment.setStatus(Payment.Status.FAILED);
        Throwable thrown = catchThrowable(() -> service.simulate(ownerId,
                new SandboxPaymentRequest("po_1", "SUCCESS")));
        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("PAYMENT_FAILED");
        verify(sandboxGateway, never()).simulatePayment(anyString(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    @Test
    void simulateFailureMarksPaymentFailedAndNotifies() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.simulatePayment("po_1", new BigDecimal("100.00"), false))
                .thenReturn(new SandboxPayment("pay_failed_1", null, false));

        PaymentStatusResponse response = service.simulate(ownerId,
                new SandboxPaymentRequest("po_1", "failure"));

        assertThat(response.status()).isEqualTo("FAILED");
        assertThat(response.failureReason()).isEqualTo("Sandbox payment was declined.");
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.FAILED);
        verify(paymentRepository).save(payment);
        verify(outboxEventRepository).save(any(OutboxEvent.class));
        verify(sandboxGateway, never()).verifyPaymentSignature(anyString(), anyString(), anyString());
    }

    @Test
    void simulateSuccessRequiresValidGeneratedSignature() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.simulatePayment("po_1", new BigDecimal("100.00"), true))
                .thenReturn(new SandboxPayment("pay_1", "bad-sig", true));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "bad-sig")).thenReturn(false);

        Throwable thrown = catchThrowable(() -> service.simulate(ownerId,
                new SandboxPaymentRequest("po_1", "SUCCESS")));

        assertThat(thrown).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Sandbox signature verification failed");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.PENDING);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void simulateSuccessCapturesPaymentAndPaysOrder() {
        when(paymentRepository.findByProviderOrderIdForUpdate("po_1")).thenReturn(Optional.of(payment));
        when(sandboxGateway.simulatePayment("po_1", new BigDecimal("100.00"), true))
                .thenReturn(new SandboxPayment("pay_1", "good-sig", true));
        when(sandboxGateway.verifyPaymentSignature("po_1", "pay_1", "good-sig")).thenReturn(true);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        PaymentStatusResponse response = service.simulate(ownerId,
                new SandboxPaymentRequest("po_1", "SUCCESS"));

        assertThat(response.status()).isEqualTo("CAPTURED");
        assertThat(response.orderStatus()).isEqualTo("PAID");
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        assertThat(payment.getProviderPaymentId()).isEqualTo("pay_1");
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.PAID);
        verify(orderRepository).save(order);
    }

    // ---------- initiate ----------

    @Test
    void initiateRejectsUnknownOrder() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> service.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), null)));

        assertThat(thrown).isInstanceOf(NotFoundException.class);
    }

    @Test
    void initiateRejectsOrderNotAwaitingPayment() {
        order.setStatus(CustomerOrder.Status.PAID);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), null)));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ORDER_NOT_PAYABLE");
        verify(sandboxGateway, never()).createOrder(anyString(), any(), anyString());
    }

    @Test
    void initiateCreatesPaymentForPayableOrder() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(sandboxGateway.createOrder("VY-ORDER001", new BigDecimal("100.00"), "USD"))
                .thenReturn("po_created");
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment saved = inv.getArgument(0);
            saved.setId(UUID.randomUUID());
            return saved;
        });

        PaymentInitResponse response = service.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), "  idem-1  "));

        assertThat(response.status()).isEqualTo("PENDING");
        assertThat(response.providerOrderId()).isEqualTo("po_created");
        assertThat(response.amount()).isEqualByComparingTo("100.00");
        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.provider()).isEqualTo("razorpay");
        assertThat(response.mode()).isEqualTo("SANDBOX");
        assertThat(response.keyId()).isEqualTo("vy_sandbox_key");
        assertThat(response.receipt()).isEqualTo("VY-ORDER001");
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.PENDING);

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        Payment saved = captor.getValue();
        assertThat(saved.getOrder()).isSameAs(order);
        assertThat(saved.getAmount()).isEqualByComparingTo("100.00");
        assertThat(saved.getStatus()).isEqualTo(Payment.Status.PENDING);
        assertThat(saved.getIdempotencyKey()).isEqualTo("idem-1");
        assertThat(saved.getProviderOrderId()).isEqualTo("po_created");
    }

    @Test
    void initiateAllowsRetryAfterPaymentFailure() {
        order.setStatus(CustomerOrder.Status.PAYMENT_FAILED);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(sandboxGateway.createOrder(anyString(), any(), anyString())).thenReturn("po_retry");

        PaymentInitResponse response = service.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), null));

        assertThat(response.providerOrderId()).isEqualTo("po_retry");
        verify(paymentRepository).save(any(Payment.class));
    }

    @Test
    void initiateIdempotencyReplayReturnsExistingPayment() {
        Payment existing = newPayment(order, Payment.Status.PENDING, "100.00");
        existing.setId(UUID.randomUUID());
        existing.setProviderOrderId("po_existing");
        existing.setIdempotencyKey("idem-1");
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdAndIdempotencyKey(order.getId(), "idem-1"))
                .thenReturn(Optional.of(existing));

        PaymentInitResponse response = service.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), "  idem-1  "));

        assertThat(response.paymentId()).isEqualTo(existing.getId());
        assertThat(response.providerOrderId()).isEqualTo("po_existing");
        verify(sandboxGateway, never()).createOrder(anyString(), any(), anyString());
        verify(paymentRepository, never()).save(any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void initiateTruncatesOverlongIdempotencyKey() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(sandboxGateway.createOrder(anyString(), any(), anyString())).thenReturn("po_new");
        String longKey = "k".repeat(150);

        service.initiate(ownerId, new InitiatePaymentRequest(order.getId(), longKey));

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        assertThat(captor.getValue().getIdempotencyKey()).hasSize(100);
    }

    @Test
    void initiateTreatsBlankIdempotencyKeyAsNull() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(sandboxGateway.createOrder(anyString(), any(), anyString())).thenReturn("po_new");

        service.initiate(ownerId, new InitiatePaymentRequest(order.getId(), "   "));

        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).save(captor.capture());
        assertThat(captor.getValue().getIdempotencyKey()).isNull();
    }

    @Test
    void initiateReportsHostedModeForNonSandboxGateway() {
        PaymentService hosted = new PaymentService(paymentRepository, orderRepository, webhookEventRepository,
                inventoryRepository, couponRepository, outboxEventRepository,
                new com.urbancart.payment.gateway.PaymentGateway() {
                    @Override public String provider() { return "stripe"; }
                    @Override public String createOrder(String r, BigDecimal a, String c) { return "stripe_order_1"; }
                    @Override public boolean verifyPaymentSignature(String o, String p, String s) { return false; }
                    @Override public boolean verifyWebhookSignature(String p, String s) { return false; }
                    @Override public RefundResult refund(Payment p, BigDecimal a, String k) { return null; }
                },
                sandboxGateway, new AppProperties(), new ObjectMapper());
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), ownerId)).thenReturn(Optional.of(order));

        PaymentInitResponse response = hosted.initiate(ownerId,
                new InitiatePaymentRequest(order.getId(), null));

        assertThat(response.mode()).isEqualTo("HOSTED");
        assertThat(response.keyId()).isNull();
        assertThat(response.provider()).isEqualTo("stripe");
    }

    // ---------- getByOrder ----------

    @Test
    void getByOrderReturnsLatestPaymentStatus() {
        when(orderRepository.findByIdAndUserId(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(payment));

        PaymentStatusResponse response = service.getByOrder(ownerId, order.getId());

        assertThat(response.id()).isEqualTo(payment.getId());
        assertThat(response.orderId()).isEqualTo(order.getId());
        assertThat(response.orderNumber()).isEqualTo("VY-ORDER001");
        assertThat(response.status()).isEqualTo("PENDING");
    }

    @Test
    void getByOrderRejectsMissingOrderOrPayment() {
        when(orderRepository.findByIdAndUserId(order.getId(), ownerId)).thenReturn(Optional.empty());
        assertThat(catchThrowable(() -> service.getByOrder(ownerId, order.getId())))
                .isInstanceOf(NotFoundException.class);

        when(orderRepository.findByIdAndUserId(order.getId(), ownerId)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of());
        assertThat(catchThrowable(() -> service.getByOrder(ownerId, order.getId())))
                .isInstanceOf(NotFoundException.class);
    }

    // ---------- expireStaleOrders ----------

    @Test
    void expireStaleOrdersReleasesReservationsCouponsAndPayments() {
        OrderItem item = orderItem(UUID.randomUUID(), 3);
        order.getItems().add(item);
        order.setCouponCode("SAVE10");
        payment.setStatus(Payment.Status.PENDING);
        Payment captured = newPayment(order, Payment.Status.CAPTURED, "100.00");
        Coupon coupon = new Coupon();
        coupon.setId(UUID.randomUUID());
        coupon.setCode("SAVE10");
        when(orderRepository.findStaleByStatus(eq(CustomerOrder.Status.PENDING_PAYMENT), any(Instant.class)))
                .thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()))
                .thenReturn(List.of(payment, captured));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon));

        service.expireStaleOrders();

        verify(inventoryRepository).releaseReserved(item.getVariant().getId(), 3);
        verify(couponRepository).decrementUsage(coupon.getId());
        assertThat(payment.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo("Payment window expired.");
        assertThat(captured.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.CANCELLED);
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.FAILED);
        assertThat(order.getCancelledAt()).isNotNull();
        verify(orderRepository).save(order);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("ORDER_EXPIRED");
    }

    @Test
    void expireStaleOrdersSkipsOrdersWhoseStatusChangedConcurrently() {
        when(orderRepository.findStaleByStatus(eq(CustomerOrder.Status.PENDING_PAYMENT), any(Instant.class)))
                .thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.empty());

        service.expireStaleOrders();

        verifyNoInteractions(inventoryRepository);
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(outboxEventRepository);
    }

    @Test
    void expireStaleOrdersSkipsOrderThatIsNoLongerPendingPayment() {
        order.setStatus(CustomerOrder.Status.PAID);
        when(orderRepository.findStaleByStatus(eq(CustomerOrder.Status.PENDING_PAYMENT), any(Instant.class)))
                .thenReturn(List.of(order));
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        service.expireStaleOrders();

        verifyNoInteractions(inventoryRepository);
        verify(orderRepository, never()).save(any());
    }

    // ---------- helpers ----------

    private CustomerOrder newOrder(CustomerOrder.Status status, CustomerOrder.PaymentStatus paymentStatus,
                                   String total) {
        CustomerOrder created = new CustomerOrder();
        created.setId(UUID.randomUUID());
        created.setOrderNumber("VY-ORDER001");
        User user = new User();
        user.setId(ownerId);
        user.setEmail("ada@example.com");
        created.setUser(user);
        created.setStatus(status);
        created.setPaymentStatus(paymentStatus);
        created.setCurrency("USD");
        created.setSubtotal(new BigDecimal(total));
        created.setTotal(new BigDecimal(total));
        created.setPaymentMethod("CARD_DEMO");
        created.setShippingMethod("STANDARD");
        created.setShippingName("Standard delivery");
        return created;
    }

    private Payment newPayment(CustomerOrder owner, Payment.Status status, String amount) {
        Payment created = new Payment();
        created.setId(UUID.randomUUID());
        created.setOrder(owner);
        created.setProvider("razorpay");
        created.setProviderOrderId("po_1");
        created.setStatus(status);
        created.setAmount(new BigDecimal(amount));
        created.setCurrency("USD");
        created.setCreatedAt(Instant.now());
        created.setUpdatedAt(Instant.now());
        return created;
    }

    private OrderItem orderItem(UUID variantId, int quantity) {
        ProductVariant variant = new ProductVariant();
        variant.setId(variantId);
        OrderItem item = new OrderItem();
        item.setId(UUID.randomUUID());
        item.setVariant(variant);
        item.setQuantity(quantity);
        item.setProductName("Wool Coat");
        return item;
    }

    private String capturedPayload(String eventId, String providerOrderId, String providerPaymentId, String amount) {
        return "{\"id\":\"" + eventId + "\",\"event\":\"payment.captured\","
                + "\"data\":{\"payment\":{\"entity\":{\"id\":\"" + providerPaymentId + "\","
                + "\"order_id\":\"" + providerOrderId + "\",\"amount\":" + amount + "}}}}";
    }
}
