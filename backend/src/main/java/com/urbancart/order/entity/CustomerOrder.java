package com.urbancart.order.entity;

import com.urbancart.payment.entity.Payment;
import com.urbancart.shipment.entity.Shipment;
import com.urbancart.user.entity.User;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "customer_order")
@Getter
@Setter
@NoArgsConstructor
public class CustomerOrder {
    public enum Status {
        PENDING_PAYMENT, PAID, PROCESSING, SHIPPED, DELIVERED,
        CANCELLED, PAYMENT_FAILED, RETURN_REQUESTED, RETURNED, REFUNDED
    }

    public enum PaymentStatus {PENDING, PAID, FAILED, REFUND_PENDING, REFUNDED}

    /** Allowed forward transitions for the order state machine. */
    public static final java.util.Map<Status, Set<Status>> TRANSITIONS = java.util.Map.ofEntries(
            java.util.Map.entry(Status.PENDING_PAYMENT, Set.of(Status.PAID, Status.CANCELLED, Status.PAYMENT_FAILED)),
            java.util.Map.entry(Status.PAYMENT_FAILED, Set.of(Status.PAID, Status.CANCELLED)),
            java.util.Map.entry(Status.PAID, Set.of(Status.PROCESSING, Status.CANCELLED)),
            java.util.Map.entry(Status.PROCESSING, Set.of(Status.SHIPPED, Status.CANCELLED)),
            java.util.Map.entry(Status.SHIPPED, Set.of(Status.DELIVERED)),
            java.util.Map.entry(Status.DELIVERED, Set.of(Status.RETURN_REQUESTED)),
            java.util.Map.entry(Status.RETURN_REQUESTED, Set.of(Status.RETURNED, Status.DELIVERED)),
            java.util.Map.entry(Status.RETURNED, Set.of(Status.REFUNDED)),
            java.util.Map.entry(Status.CANCELLED, Set.of()),
            java.util.Map.entry(Status.REFUNDED, Set.of())
    );

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_number", nullable = false, unique = true, length = 32)
    private String orderNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 24)
    private PaymentStatus paymentStatus;

    @Column(nullable = false, length = 3)
    private String currency = "USD";

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal discount = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal shipping = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal tax = BigDecimal.ZERO;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Column(name = "coupon_code", length = 40)
    private String couponCode;

    @Column(name = "shipping_method", nullable = false, length = 24)
    private String shippingMethod;

    @Column(name = "shipping_name", nullable = false, length = 120)
    private String shippingName;

    @Column(name = "payment_method", nullable = false, length = 40)
    private String paymentMethod;

    @Column(name = "customer_email", nullable = false, length = 320)
    private String customerEmail;

    @Column(name = "customer_name", nullable = false, length = 160)
    private String customerName;

    @Column(name = "customer_phone", nullable = false, length = 32)
    private String customerPhone;

    @Column(name = "shipping_line1", nullable = false, length = 200)
    private String shippingLine1;

    @Column(name = "shipping_line2", length = 200)
    private String shippingLine2;

    @Column(name = "shipping_city", nullable = false, length = 100)
    private String shippingCity;

    @Column(name = "shipping_state", nullable = false, length = 100)
    private String shippingState;

    @Column(name = "shipping_postal_code", nullable = false, length = 24)
    private String shippingPostalCode;

    @Column(name = "shipping_country", nullable = false, length = 80)
    private String shippingCountry;

    @Column(length = 500)
    private String notes;

    @Column(name = "idempotency_key", length = 80)
    private String idempotencyKey;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt = Instant.now();

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<OrderItem> items = new ArrayList<>();

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("createdAt DESC")
    private List<Payment> payments = new ArrayList<>();

    @OneToOne(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private Shipment shipment;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private Instant updatedAt;

    public void addItem(OrderItem item) {
        item.setOrder(this);
        items.add(item);
    }

    public boolean canTransitionTo(Status target) {
        if (status == null || target == null) return false;
        return TRANSITIONS.getOrDefault(status, Set.of()).contains(target);
    }

    public boolean isTerminal() {
        return status == Status.CANCELLED || status == Status.REFUNDED;
    }
}
