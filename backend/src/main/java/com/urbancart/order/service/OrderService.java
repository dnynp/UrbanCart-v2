package com.urbancart.order.service;

import com.urbancart.checkout.dto.CheckoutDtos.*;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.payment.entity.Payment;
import com.urbancart.payment.gateway.PaymentGateway;
import com.urbancart.payment.repository.PaymentRepository;
import com.urbancart.shipment.entity.Shipment;
import com.urbancart.shipment.repository.ShipmentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {
    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final ShipmentRepository shipmentRepository;
    private final InventoryRepository inventoryRepository;
    private final CouponRepository couponRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PaymentGateway paymentGateway;

    @Transactional(readOnly = true)
    public OrderResponse getForUser(UUID userId, UUID orderId) {
        return toResponse(requireUserOrder(userId, orderId));
    }

    @Transactional(readOnly = true)
    public List<OrderSummaryResponse> listForUser(UUID userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public Page<OrderSummaryResponse> pageForUser(UUID userId, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size)),
                Sort.by(Sort.Order.desc("createdAt")));
        return orderRepository.findByUserId(userId, pageable).map(this::toSummary);
    }

    @Transactional(readOnly = true)
    public Page<OrderSummaryResponse> adminList(String status, String search, int page, int size) {
        org.springframework.data.jpa.domain.Specification<CustomerOrder> spec = (root, cq, cb) -> {
            java.util.List<jakarta.persistence.criteria.Predicate> predicates = new java.util.ArrayList<>();
            if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
                try {
                    predicates.add(cb.equal(root.get("status"),
                            CustomerOrder.Status.valueOf(status.trim().toUpperCase(Locale.ROOT))));
                } catch (IllegalArgumentException ex) {
                    throw new BadRequestException("INVALID_STATUS", "Unknown order status filter.");
                }
            }
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(cb.like(cb.lower(root.get("orderNumber")), pattern),
                        cb.like(cb.lower(root.get("customerEmail")), pattern),
                        cb.like(cb.lower(root.get("customerName")), pattern)));
            }
            return cb.and(predicates.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size)),
                Sort.by(Sort.Order.desc("createdAt")));
        return orderRepository.findAll(spec, pageable).map(this::toSummary);
    }

    @Transactional(readOnly = true)
    public OrderResponse adminGet(UUID orderId) {
        return toResponse(orderRepository.findById(orderId).orElseThrow(() -> new NotFoundException("Order not found.")));
    }

    @Transactional
    public OrderResponse requestReturn(UUID userId, UUID orderId, String reason) {
        CustomerOrder order = orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
        if (order.getStatus() != CustomerOrder.Status.DELIVERED) {
            throw new ConflictException("INVALID_STATE", "Only delivered orders can be returned.");
        }
        order.setStatus(CustomerOrder.Status.RETURN_REQUESTED);
        if (reason != null && !reason.isBlank()) {
            String note = "Return reason: " + reason.trim();
            order.setNotes(order.getNotes() == null ? note.substring(0, Math.min(500, note.length()))
                    : (order.getNotes() + " | " + note).substring(0, Math.min(500, (order.getNotes() + " | " + note).length())));
        }
        orderRepository.save(order);
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_RETURN_REQUESTED",
                Map.of("orderId", order.getId().toString(), "orderNumber", order.getOrderNumber())));
        return toResponse(order);
    }

    @Transactional
    public OrderResponse cancelByUser(UUID userId, UUID orderId) {
        CustomerOrder order = orderRepository.findByIdAndUserIdForUpdate(orderId, userId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
        if (order.getStatus() == CustomerOrder.Status.CANCELLED) return toResponse(order);
        if (order.getStatus() != CustomerOrder.Status.PENDING_PAYMENT && order.getStatus() != CustomerOrder.Status.PAYMENT_FAILED) {
            throw new ConflictException("INVALID_STATE", "This order can no longer be cancelled online. Request a return once it has been delivered.");
        }
        cancelInternal(order, "Cancelled by customer");
        return toResponse(order);
    }

    /** Full administrative state transition with the side effects attached to each state. */
    @Transactional
    public OrderResponse adminUpdateStatus(UUID orderId, AdminOrderStatusRequest request) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
        CustomerOrder.Status target;
        try {
            target = CustomerOrder.Status.valueOf(request.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_STATUS", "Unknown order status.");
        }
        if (target == CustomerOrder.Status.PAID || target == CustomerOrder.Status.PAYMENT_FAILED
                || target == CustomerOrder.Status.PENDING_PAYMENT) {
            throw new BadRequestException("INVALID_TRANSITION", "Payment states are controlled by the payment workflow only.");
        }
        if (order.getStatus() == target) return toResponse(order);
        if (!order.canTransitionTo(target)) {
            throw new ConflictException("INVALID_TRANSITION",
                    "Order cannot move from " + order.getStatus() + " to " + target + ".");
        }
        switch (target) {
            case CANCELLED -> cancelInternal(order, request.note() == null ? "Cancelled by admin" : request.note());
            case SHIPPED -> {
                Shipment shipment = shipmentOf(order);
                shipment.setCarrier(blankToDefault(request.carrier(), "UrbanCart Express"));
                shipment.setTrackingNumber(blankToDefault(request.trackingNumber(), "VY" + order.getOrderNumber().replace("VY-", "")));
                shipment.setStatus(Shipment.Status.SHIPPED);
                shipment.setShippedAt(Instant.now());
                shipmentRepository.save(shipment);
                order.setStatus(target);
            }
            case DELIVERED -> {
                Shipment shipment = shipmentOf(order);
                shipment.setStatus(Shipment.Status.DELIVERED);
                if (shipment.getShippedAt() == null) shipment.setShippedAt(Instant.now());
                shipment.setDeliveredAt(Instant.now());
                shipmentRepository.save(shipment);
                order.setStatus(target);
            }
            case RETURNED -> {
                restock(order);
                order.setStatus(target);
            }
            case REFUNDED -> {
                // The return must have been received before money is refunded.
                refundCapturedPayment(order, "Refund for returned order " + order.getOrderNumber());
                order.setPaymentStatus(CustomerOrder.PaymentStatus.REFUNDED);
                order.setStatus(target);
            }
            case RETURN_REQUESTED, PROCESSING -> order.setStatus(target);
            default -> throw new ConflictException("INVALID_TRANSITION", "Unsupported order transition.");
        }
        orderRepository.save(order);
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_STATUS_CHANGED",
                Map.of("orderId", order.getId().toString(), "from", order.getStatus().name(), "to", target.name())));
        return toResponse(order);
    }

    private void cancelInternal(CustomerOrder order, String reason) {
        if (!order.canTransitionTo(CustomerOrder.Status.CANCELLED)) {
            throw new ConflictException("INVALID_STATE", "This order can no longer be cancelled.");
        }
        CustomerOrder.Status previous = order.getStatus();
        if (previous == CustomerOrder.Status.PENDING_PAYMENT || previous == CustomerOrder.Status.PAYMENT_FAILED) {
            for (OrderItem item : order.getItems()) {
                if (item.getVariant() != null) {
                    inventoryRepository.releaseReserved(item.getVariant().getId(), item.getQuantity());
                }
            }
            if (order.getCouponCode() != null) {
                couponRepository.findByCodeIgnoreCase(order.getCouponCode())
                        .ifPresent(coupon -> couponRepository.decrementUsage(coupon.getId()));
            }
            for (Payment payment : paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())) {
                if (payment.getStatus() == Payment.Status.CREATED || payment.getStatus() == Payment.Status.PENDING) {
                    payment.setStatus(Payment.Status.FAILED);
                    payment.setFailureReason(truncate(reason));
                    paymentRepository.save(payment);
                }
            }
            if (order.getPaymentStatus() == CustomerOrder.PaymentStatus.PENDING) {
                order.setPaymentStatus(CustomerOrder.PaymentStatus.FAILED);
            }
        } else if (previous == CustomerOrder.Status.PAID || previous == CustomerOrder.Status.PROCESSING) {
            refundCapturedPayment(order, reason);
            restock(order);
            order.setPaymentStatus(CustomerOrder.PaymentStatus.REFUNDED);
        }
        order.setStatus(CustomerOrder.Status.CANCELLED);
        order.setCancelledAt(Instant.now());
        orderRepository.save(order);
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_CANCELLED",
                Map.of("orderId", order.getId().toString(), "orderNumber", order.getOrderNumber(), "reason", reason)));
    }

    private void refundCapturedPayment(CustomerOrder order, String reason) {
        Payment captured = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()).stream()
                .filter(p -> p.getStatus() == Payment.Status.CAPTURED)
                .findFirst()
                .orElseThrow(() -> new ConflictException("PAYMENT_NOT_CAPTURED", "No captured payment exists to refund."));
        BigDecimal remaining = captured.getAmount().subtract(captured.getRefundedAmount());
        if (remaining.signum() <= 0) return;
        PaymentGateway.RefundResult result = paymentGateway.refund(captured, remaining,
                "refund:" + captured.getId() + ":" + remaining.toPlainString());
        if (!result.succeeded()) {
            throw new ConflictException("REFUND_FAILED", "The refund could not be processed: " + result.message());
        }
        captured.setStatus(Payment.Status.REFUNDED);
        captured.setRefundedAmount(captured.getAmount());
        paymentRepository.save(captured);
        log.info("Refunded payment {} for order {} ({})", captured.getId(), order.getOrderNumber(), reason);
    }

    private void restock(CustomerOrder order) {
        for (OrderItem item : order.getItems()) {
            if (item.getVariant() != null) {
                inventoryRepository.restock(item.getVariant().getId(), item.getQuantity());
            }
        }
    }

    private Shipment shipmentOf(CustomerOrder order) {
        if (order.getShipment() != null) return order.getShipment();
        return shipmentRepository.findByOrderId(order.getId()).orElseGet(() -> {
            Shipment shipment = new Shipment();
            shipment.setOrder(order);
            order.setShipment(shipment);
            return shipment;
        });
    }

    private CustomerOrder requireUserOrder(UUID userId, UUID orderId) {
        return orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> new NotFoundException("Order not found."));
    }

    public OrderResponse toResponse(CustomerOrder order) {
        List<OrderItemResponse> items = order.getItems().stream().map(item -> new OrderItemResponse(
                item.getId(), item.getProduct().getId(), item.getVariant() == null ? null : item.getVariant().getId(),
                item.getProductName(), item.getProductSlug(), item.getImageUrl(), item.getSku(), item.getColor(),
                item.getSize(), item.getUnitPrice(), item.getQuantity(), item.getLineTotal())).toList();
        List<PaymentSummary> payments = paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()).stream()
                .map(p -> new PaymentSummary(p.getId(), p.getProvider(), p.getProviderOrderId(), p.getProviderPaymentId(),
                        p.getStatus().name(), p.getAmount(), p.getCurrency(), p.getFailureReason(), p.getRefundedAmount(),
                        p.isSignatureVerified(), p.getCreatedAt(), p.getUpdatedAt())).toList();
        Shipment shipment = order.getShipment();
        ShipmentResponse shipmentResponse = shipment == null ? null : new ShipmentResponse(shipment.getCarrier(),
                shipment.getTrackingNumber(), shipment.getStatus().name(), shipment.getShippedAt(), shipment.getDeliveredAt());
        return new OrderResponse(order.getId(), order.getOrderNumber(), order.getUser().getId(), order.getStatus().name(),
                order.getPaymentStatus().name(), order.getCurrency(), order.getCustomerEmail(), order.getCustomerName(),
                order.getCustomerPhone(), order.getShippingLine1(), order.getShippingLine2(), order.getShippingCity(),
                order.getShippingState(), order.getShippingPostalCode(), order.getShippingCountry(),
                order.getShippingMethod(), order.getShippingName(), order.getPaymentMethod(), order.getCouponCode(),
                order.getNotes(), order.getSubtotal(), order.getDiscount(), order.getShipping(), order.getTax(),
                order.getTotal(), items, payments, shipmentResponse, order.getPlacedAt(), order.getPaidAt(),
                order.getCancelledAt(), order.getCreatedAt(), order.getUpdatedAt());
    }

    public OrderSummaryResponse toSummary(CustomerOrder order) {
        int itemCount = order.getItems().stream().mapToInt(OrderItem::getQuantity).sum();
        OrderItem first = order.getItems().isEmpty() ? null : order.getItems().get(0);
        return new OrderSummaryResponse(order.getId(), order.getOrderNumber(), order.getStatus().name(),
                order.getPaymentStatus().name(), itemCount, order.getCurrency(), order.getTotal(),
                first == null ? null : first.getProductName(), first == null ? null : first.getImageUrl(),
                order.getPlacedAt(), order.getCreatedAt());
    }

    private String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String truncate(String value) {
        return value == null ? null : value.substring(0, Math.min(240, value.length()));
    }
}
