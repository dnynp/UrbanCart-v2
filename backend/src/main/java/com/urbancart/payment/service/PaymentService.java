package com.urbancart.payment.service;

import com.fasterxml.jackson.databind.JsonNode;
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
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.payment.dto.PaymentDtos.*;
import com.urbancart.payment.entity.Payment;
import com.urbancart.payment.entity.WebhookEvent;
import com.urbancart.payment.gateway.PaymentGateway;
import com.urbancart.payment.gateway.SandboxPaymentGateway;
import com.urbancart.payment.repository.PaymentRepository;
import com.urbancart.payment.repository.WebhookEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final WebhookEventRepository webhookEventRepository;
    private final InventoryRepository inventoryRepository;
    private final CouponRepository couponRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PaymentGateway paymentGateway;
    private final SandboxPaymentGateway sandboxPaymentGateway;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    @Value("${app.orders.pending-payment-timeout:PT30M}")
    private Duration pendingPaymentTimeout;

    @Transactional
    public PaymentInitResponse initiate(UUID userId, InitiatePaymentRequest request) {
        CustomerOrder order = orderRepository.findByIdAndUserIdForUpdate(request.orderId(), userId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
        if (order.getStatus() != CustomerOrder.Status.PENDING_PAYMENT
                && order.getStatus() != CustomerOrder.Status.PAYMENT_FAILED) {
            throw new ConflictException("ORDER_NOT_PAYABLE", "This order is not awaiting payment.");
        }
        String key = request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                ? null : request.idempotencyKey().trim().substring(0, Math.min(100, request.idempotencyKey().trim().length()));
        if (key != null) {
            Payment existing = paymentRepository.findByOrderIdAndIdempotencyKey(order.getId(), key).orElse(null);
            if (existing != null) return toInitResponse(existing, order);
        }
        String providerOrderId = paymentGateway.createOrder(order.getOrderNumber(), order.getTotal(), order.getCurrency());
        Payment payment = new Payment();
        payment.setOrder(order);
        payment.setProvider(paymentGateway.provider());
        payment.setProviderOrderId(providerOrderId);
        payment.setStatus(Payment.Status.PENDING);
        payment.setAmount(order.getTotal());
        payment.setCurrency(order.getCurrency());
        payment.setIdempotencyKey(key);
        payment = paymentRepository.save(payment);
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PENDING);
        orderRepository.save(order);
        return toInitResponse(payment, order);
    }

    @Transactional
    public PaymentStatusResponse verify(UUID userId, VerifyPaymentRequest request) {
        Payment payment = paymentRepository.findByProviderOrderIdForUpdate(request.providerOrderId())
                .orElseThrow(() -> new NotFoundException("Payment not found."));
        ensureOwner(payment, userId);
        if (payment.getStatus() == Payment.Status.CAPTURED || payment.getStatus() == Payment.Status.REFUNDED) {
            return statusOf(payment);
        }
        if (payment.getStatus() == Payment.Status.FAILED) {
            throw new ConflictException("PAYMENT_FAILED", "This payment attempt failed. Start a new payment attempt.");
        }
        if (!paymentGateway.verifyPaymentSignature(request.providerOrderId(), request.providerPaymentId(), request.signature())) {
            throw new BadRequestException("PAYMENT_SIGNATURE_INVALID", "Payment signature verification failed.");
        }
        applySuccess(payment, request.providerPaymentId());
        return statusOf(payment);
    }

    @Transactional
    public PaymentStatusResponse simulate(UUID userId, SandboxPaymentRequest request) {
        if (!"razorpay".equals(paymentGateway.provider())) {
            throw new BadRequestException("SANDBOX_DISABLED", "Sandbox simulation is only available with the sandbox provider.");
        }
        Payment payment = paymentRepository.findByProviderOrderIdForUpdate(request.providerOrderId())
                .orElseThrow(() -> new NotFoundException("Payment not found."));
        ensureOwner(payment, userId);
        if (payment.getStatus() == Payment.Status.CAPTURED) return statusOf(payment);
        if (payment.getStatus() == Payment.Status.FAILED) {
            throw new ConflictException("PAYMENT_FAILED", "This payment attempt failed. Start a new payment attempt.");
        }
        boolean success = "SUCCESS".equalsIgnoreCase(request.outcome());
        SandboxPaymentGateway.SandboxPayment result =
                sandboxPaymentGateway.simulatePayment(payment.getProviderOrderId(), payment.getAmount(), success);
        if (!success) {
            applyFailure(payment, "Sandbox payment was declined.");
            return statusOf(payment);
        }
        if (!paymentGateway.verifyPaymentSignature(payment.getProviderOrderId(), result.providerPaymentId(), result.signature())) {
            throw new IllegalStateException("Sandbox signature verification failed");
        }
        applySuccess(payment, result.providerPaymentId());
        return statusOf(payment);
    }

    @Transactional(readOnly = true)
    public PaymentStatusResponse getByOrder(UUID userId, UUID orderId) {
        CustomerOrder order = orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
        Payment payment = paymentRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("No payment found for this order."));
        return PaymentStatusResponse.from(payment, order.getOrderNumber(), order.getStatus().name(),
                order.getPaymentStatus().name());
    }

    /** Verifies and processes provider webhooks. Signature is checked before any parsing. */
    @Transactional
    public MessageResponse handleWebhook(String rawPayload, String signature, String eventHeader) {
        if (!paymentGateway.verifyWebhookSignature(rawPayload, signature)) {
            throw new UnauthorizedException("INVALID_WEBHOOK_SIGNATURE", "Webhook signature verification failed.");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(rawPayload);
        } catch (Exception ex) {
            throw new BadRequestException("INVALID_WEBHOOK_PAYLOAD", "Webhook payload is not valid JSON.");
        }
        String eventType = root.path("event").asText("");
        String eventId = root.path("id").asText("");
        if (eventId.isBlank()) eventId = eventHeader == null ? Hashing.sha256Hex(rawPayload) : eventHeader;
        String provider = paymentGateway.provider();
        if (webhookEventRepository.existsByProviderAndEventId(provider, eventId)) {
            return new MessageResponse("Webhook already processed.");
        }
        WebhookEvent event = new WebhookEvent();
        event.setProvider(provider);
        event.setEventId(eventId.substring(0, Math.min(160, eventId.length())));
        event.setEventType(eventType.isBlank() ? "unknown" : eventType.substring(0, Math.min(80, eventType.length())));
        event.setPayloadHash(Hashing.sha256Hex(rawPayload));
        webhookEventRepository.save(event);

        if ("payment.captured".equals(eventType) || "payment.failed".equals(eventType)) {
            JsonNode entity = root.path("data").path("payment").path("entity");
            String providerOrderId = entity.path("order_id").asText("");
            Payment payment = paymentRepository.findByProviderOrderIdForUpdate(providerOrderId).orElse(null);
            if (payment != null) {
                if ("payment.captured".equals(eventType)) {
                    JsonNode amountNode = entity.path("amount");
                    if (!amountNode.isMissingNode() && amountNode.isNumber()
                            && amountNode.decimalValue().compareTo(payment.getAmount()) != 0) {
                        throw new BadRequestException("AMOUNT_MISMATCH", "Webhook amount does not match the payment.");
                    }
                    if (payment.getStatus() == Payment.Status.PENDING) {
                        applySuccess(payment, entity.path("id").asText("webhook_" + eventId));
                    }
                } else if (payment.getStatus() == Payment.Status.PENDING) {
                    applyFailure(payment, entity.path("error_description").asText("Payment failed at provider."));
                }
            }
        }
        return new MessageResponse("Webhook processed.");
    }

    private void applySuccess(Payment payment, String providerPaymentId) {
        CustomerOrder order = orderRepository.findByIdForUpdate(payment.getOrder().getId())
                .orElseThrow(() -> new NotFoundException("Order not found."));
        if (order.getStatus() == CustomerOrder.Status.PAID || order.getStatus() == CustomerOrder.Status.PROCESSING
                || order.getStatus() == CustomerOrder.Status.SHIPPED || order.getStatus() == CustomerOrder.Status.DELIVERED) {
            // Idempotent replay: the money was already captured earlier.
            if (payment.getStatus() != Payment.Status.CAPTURED) {
                payment.setStatus(Payment.Status.CAPTURED);
                payment.setProviderPaymentId(providerPaymentId);
                payment.setSignatureVerified(true);
                paymentRepository.save(payment);
            }
            return;
        }
        if (!order.canTransitionTo(CustomerOrder.Status.PAID)) {
            throw new ConflictException("ORDER_NOT_PAYABLE", "This order can no longer be paid.");
        }
        if (payment.getAmount().compareTo(order.getTotal()) != 0) {
            throw new ConflictException("AMOUNT_MISMATCH", "Payment amount does not match the order total.");
        }
        for (OrderItem item : order.getItems()) {
            if (item.getVariant() == null) continue;
            if (inventoryRepository.confirmReserved(item.getVariant().getId(), item.getQuantity()) != 1) {
                throw new ConflictException("INVENTORY_CONFIRM_FAILED",
                        "Stock reservation for " + item.getProductName() + " is no longer valid.");
            }
        }
        Instant now = Instant.now();
        payment.setStatus(Payment.Status.CAPTURED);
        payment.setProviderPaymentId(providerPaymentId);
        payment.setSignatureVerified(true);
        payment.setFailureReason(null);
        paymentRepository.save(payment);
        for (Payment other : paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())) {
            if (!other.getId().equals(payment.getId())
                    && (other.getStatus() == Payment.Status.PENDING || other.getStatus() == Payment.Status.CREATED)) {
                other.setStatus(Payment.Status.FAILED);
                other.setFailureReason("Superseded by a successful payment.");
                paymentRepository.save(other);
            }
        }
        order.setStatus(CustomerOrder.Status.PAID);
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PAID);
        order.setPaidAt(now);
        orderRepository.save(order);
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_PAID",
                Map.of("orderId", order.getId().toString(), "orderNumber", order.getOrderNumber(),
                        "paymentId", payment.getId().toString(), "total", order.getTotal().toPlainString())));
        log.info("Payment captured for order {} ({})", order.getOrderNumber(), payment.getProviderOrderId());
    }

    private void applyFailure(Payment payment, String reason) {
        CustomerOrder order = payment.getOrder();
        payment.setStatus(Payment.Status.FAILED);
        payment.setFailureReason(reason == null ? "Payment failed." : reason.substring(0, Math.min(240, reason.length())));
        paymentRepository.save(payment);
        if (order.getStatus() == CustomerOrder.Status.PENDING_PAYMENT
                && order.getPaymentStatus() == CustomerOrder.PaymentStatus.PENDING) {
            // Inventory stays reserved while the order is pending so the customer can retry.
            order.setPaymentStatus(CustomerOrder.PaymentStatus.FAILED);
            orderRepository.save(order);
        }
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "PAYMENT_FAILED",
                Map.of("orderId", order.getId().toString(), "paymentId", payment.getId().toString())));
    }

    /** Cancels abandoned PENDING_PAYMENT orders and releases their reservations. */
    @Scheduled(fixedDelayString = "${app.orders.cleanup-interval:PT5M}", initialDelayString = "${app.orders.cleanup-initial-delay:PT1M}")
    @Transactional
    public void expireStaleOrders() {
        Instant cutoff = Instant.now().minus(pendingPaymentTimeout);
        List<CustomerOrder> stale = orderRepository.findStaleByStatus(CustomerOrder.Status.PENDING_PAYMENT, cutoff);
        for (CustomerOrder candidate : stale) {
            CustomerOrder order = orderRepository.findByIdForUpdate(candidate.getId()).orElse(null);
            if (order == null || order.getStatus() != CustomerOrder.Status.PENDING_PAYMENT) continue;
            for (OrderItem item : order.getItems()) {
                if (item.getVariant() != null) inventoryRepository.releaseReserved(item.getVariant().getId(), item.getQuantity());
            }
            if (order.getCouponCode() != null) {
                couponRepository.findByCodeIgnoreCase(order.getCouponCode())
                        .ifPresent(coupon -> couponRepository.decrementUsage(coupon.getId()));
            }
            for (Payment payment : paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())) {
                if (payment.getStatus() == Payment.Status.PENDING || payment.getStatus() == Payment.Status.CREATED) {
                    payment.setStatus(Payment.Status.FAILED);
                    payment.setFailureReason("Payment window expired.");
                    paymentRepository.save(payment);
                }
            }
            order.setStatus(CustomerOrder.Status.CANCELLED);
            if (order.getPaymentStatus() == CustomerOrder.PaymentStatus.PENDING) {
                order.setPaymentStatus(CustomerOrder.PaymentStatus.FAILED);
            }
            order.setCancelledAt(Instant.now());
            orderRepository.save(order);
            outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_EXPIRED",
                    Map.of("orderId", order.getId().toString(), "orderNumber", order.getOrderNumber())));
        }
    }

    private void ensureOwner(Payment payment, UUID userId) {
        if (!payment.getOrder().getUser().getId().equals(userId)) {
            throw new NotFoundException("Payment not found.");
        }
    }

    private PaymentInitResponse toInitResponse(Payment payment, CustomerOrder order) {
        boolean sandbox = paymentGateway instanceof SandboxPaymentGateway;
        return new PaymentInitResponse(payment.getId(), payment.getProvider(), payment.getProviderOrderId(),
                payment.getAmount(), payment.getCurrency(), sandbox ? sandboxPaymentGateway.keyId() : null,
                sandbox ? "SANDBOX" : "HOSTED", payment.getStatus().name(), order.getOrderNumber());
    }

    private PaymentStatusResponse statusOf(Payment payment) {
        CustomerOrder order = payment.getOrder();
        return PaymentStatusResponse.from(payment, order.getOrderNumber(), order.getStatus().name(),
                order.getPaymentStatus().name());
    }
}
