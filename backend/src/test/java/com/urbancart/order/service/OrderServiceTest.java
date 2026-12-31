package com.urbancart.order.service;

import com.urbancart.checkout.dto.CheckoutDtos.AdminOrderStatusRequest;
import com.urbancart.checkout.dto.CheckoutDtos.OrderResponse;
import com.urbancart.common.exception.ApiException;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.payment.entity.Payment;
import com.urbancart.payment.gateway.PaymentGateway;
import com.urbancart.payment.gateway.PaymentGateway.RefundResult;
import com.urbancart.payment.repository.PaymentRepository;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.shipment.entity.Shipment;
import com.urbancart.shipment.repository.ShipmentRepository;
import com.urbancart.user.entity.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private ShipmentRepository shipmentRepository;
    @Mock
    private InventoryRepository inventoryRepository;
    @Mock
    private CouponRepository couponRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private PaymentGateway paymentGateway;

    private OrderService service;
    private UUID userId;
    private CustomerOrder order;

    @BeforeEach
    void setUp() {
        service = new OrderService(orderRepository, paymentRepository, shipmentRepository, inventoryRepository,
                couponRepository, outboxEventRepository, paymentGateway);
        lenient().when(orderRepository.save(any(CustomerOrder.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(shipmentRepository.save(any(Shipment.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(inv -> inv.getArgument(0));
        lenient().when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(any()))
                .thenReturn(new ArrayList<>());

        userId = UUID.randomUUID();
        order = order(CustomerOrder.Status.PENDING_PAYMENT, CustomerOrder.PaymentStatus.PENDING);
    }

    // ---------- requestReturn ----------

    @Test
    void requestReturnMovesDeliveredOrderAndAppendsReason() {
        order.setStatus(CustomerOrder.Status.DELIVERED);
        order.setNotes("Leave at door");
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));

        OrderResponse response = service.requestReturn(userId, order.getId(), "  Too small  ");

        assertThat(response.status()).isEqualTo("RETURN_REQUESTED");
        assertThat(order.getNotes()).isEqualTo("Leave at door | Return reason: Too small");
        verify(orderRepository).save(order);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("ORDER_RETURN_REQUESTED");
    }

    @Test
    void requestReturnRejectsNonDeliveredOrder() {
        order.setStatus(CustomerOrder.Status.SHIPPED);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.requestReturn(userId, order.getId(), "reason"));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_STATE");
        verify(orderRepository, never()).save(any());
    }

    @Test
    void requestReturnRejectsUnknownOrder() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.empty());

        assertThat(catchThrowable(() -> service.requestReturn(userId, order.getId(), "reason")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void requestReturnWithoutReasonLeavesNotesUntouched() {
        order.setStatus(CustomerOrder.Status.DELIVERED);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));

        service.requestReturn(userId, order.getId(), "   ");

        assertThat(order.getNotes()).isNull();
    }

    // ---------- cancelByUser ----------

    @Test
    void cancelByUserReleasesReservationsCouponAndPendingPayments() {
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 2);
        order.setCouponCode("SAVE10");
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PENDING);
        Payment pending = payment(order, Payment.Status.PENDING, "100.00");
        Payment captured = payment(order, Payment.Status.CAPTURED, "100.00");
        Coupon coupon = coupon("SAVE10");
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId()))
                .thenReturn(List.of(pending, captured));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon));

        OrderResponse response = service.cancelByUser(userId, order.getId());

        assertThat(response.status()).isEqualTo("CANCELLED");
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.CANCELLED);
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.FAILED);
        assertThat(order.getCancelledAt()).isNotNull();
        verify(inventoryRepository).releaseReserved(item.getVariant().getId(), 2);
        verify(couponRepository).decrementUsage(coupon.getId());
        assertThat(pending.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(pending.getFailureReason()).isEqualTo("Cancelled by customer");
        assertThat(captured.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("ORDER_CANCELLED");
    }

    @Test
    void cancelByUserIsIdempotentForAlreadyCancelledOrder() {
        order.setStatus(CustomerOrder.Status.CANCELLED);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of());

        OrderResponse response = service.cancelByUser(userId, order.getId());

        assertThat(response.status()).isEqualTo("CANCELLED");
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(inventoryRepository, outboxEventRepository);
    }

    @Test
    void cancelByUserAllowsPaymentFailedOrder() {
        order.setStatus(CustomerOrder.Status.PAYMENT_FAILED);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));

        OrderResponse response = service.cancelByUser(userId, order.getId());

        assertThat(response.status()).isEqualTo("CANCELLED");
        verify(orderRepository).save(order);
    }

    @Test
    void cancelByUserRejectsPaidOrder() {
        order.setStatus(CustomerOrder.Status.PAID);
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.cancelByUser(userId, order.getId()));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_STATE");
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(inventoryRepository);
    }

    @Test
    void cancelByUserRejectsUnknownOrder() {
        when(orderRepository.findByIdAndUserIdForUpdate(order.getId(), userId)).thenReturn(Optional.empty());

        assertThat(catchThrowable(() -> service.cancelByUser(userId, order.getId())))
                .isInstanceOf(NotFoundException.class);
    }

    // ---------- adminUpdateStatus ----------

    @Test
    void adminUpdateStatusRejectsUnknownStatus() {
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("  nope ", null, null, null)));

        assertThat(thrown).isInstanceOf(BadRequestException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_STATUS");
    }

    @Test
    void adminUpdateStatusRejectsPaymentControlledTargets() {
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        for (String target : List.of("PAID", "PAYMENT_FAILED", "PENDING_PAYMENT")) {
            Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                    new AdminOrderStatusRequest(target, null, null, null)));
            assertThat(thrown).as(target).isInstanceOf(BadRequestException.class);
            assertThat(((ApiException) thrown).getCode()).as(target).isEqualTo("INVALID_TRANSITION");
        }
        verify(orderRepository, never()).save(any());
    }

    @Test
    void adminUpdateStatusReturnsUnchangedWhenTargetEqualsCurrent() {
        order.setStatus(CustomerOrder.Status.PROCESSING);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("processing", null, null, null));

        assertThat(response.status()).isEqualTo("PROCESSING");
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(outboxEventRepository, inventoryRepository, shipmentRepository);
    }

    @Test
    void adminUpdateStatusRejectsForbiddenTransition() {
        order.setStatus(CustomerOrder.Status.SHIPPED);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("PROCESSING", null, null, null)));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_TRANSITION");
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.SHIPPED);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void adminUpdateStatusMovesPaidToProcessing() {
        order.setStatus(CustomerOrder.Status.PAID);
        when(orderRepository.findByOrderNumber(anyString())).thenReturn(Optional.empty());
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("PROCESSING", null, null, null));

        assertThat(response.status()).isEqualTo("PROCESSING");
        verify(orderRepository).save(order);
        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("ORDER_STATUS_CHANGED");
    }

    @Test
    void adminUpdateStatusProcessingToShippedCreatesShipmentWithDefaults() {
        order.setStatus(CustomerOrder.Status.PROCESSING);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(shipmentRepository.findByOrderId(order.getId())).thenReturn(Optional.empty());

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("SHIPPED", "  ", "  ", null));

        assertThat(response.status()).isEqualTo("SHIPPED");
        assertThat(order.getShipment()).isNotNull();
        Shipment shipment = order.getShipment();
        assertThat(shipment.getCarrier()).isEqualTo("UrbanCart Express");
        assertThat(shipment.getTrackingNumber()).isEqualTo("VYORDER001");
        assertThat(shipment.getStatus()).isEqualTo(Shipment.Status.SHIPPED);
        assertThat(shipment.getShippedAt()).isNotNull();
        verify(shipmentRepository).save(shipment);
        verify(orderRepository).save(order);
    }

    @Test
    void adminUpdateStatusUsesProvidedCarrierAndTracking() {
        order.setStatus(CustomerOrder.Status.PROCESSING);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(shipmentRepository.findByOrderId(order.getId())).thenReturn(Optional.empty());

        service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("SHIPPED", " DHL ", " TRK-123 ", null));

        Shipment shipment = order.getShipment();
        assertThat(shipment.getCarrier()).isEqualTo("DHL");
        assertThat(shipment.getTrackingNumber()).isEqualTo("TRK-123");
    }

    @Test
    void adminUpdateStatusShippedToDeliveredUpdatesShipment() {
        order.setStatus(CustomerOrder.Status.SHIPPED);
        Shipment shipment = new Shipment();
        shipment.setOrder(order);
        shipment.setStatus(Shipment.Status.SHIPPED);
        shipment.setShippedAt(Instant.now().minusSeconds(3600));
        order.setShipment(shipment);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("DELIVERED", null, null, null));

        assertThat(response.status()).isEqualTo("DELIVERED");
        assertThat(shipment.getStatus()).isEqualTo(Shipment.Status.DELIVERED);
        assertThat(shipment.getDeliveredAt()).isNotNull();
        assertThat(shipment.getShippedAt()).isNotNull();
        verify(shipmentRepository).save(shipment);
    }

    @Test
    void adminUpdateStatusDeliveredToReturnRequested() {
        order.setStatus(CustomerOrder.Status.DELIVERED);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("RETURN_REQUESTED", null, null, null));

        assertThat(response.status()).isEqualTo("RETURN_REQUESTED");
        verify(orderRepository).save(order);
    }

    @Test
    void adminUpdateStatusReturnRequestedToReturnedRestocksItems() {
        order.setStatus(CustomerOrder.Status.RETURN_REQUESTED);
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 4);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("RETURNED", null, null, null));

        assertThat(response.status()).isEqualTo("RETURNED");
        verify(inventoryRepository).restock(item.getVariant().getId(), 4);
    }

    @Test
    void adminUpdateStatusReturnedToRefundedRefundsCapturedPayment() {
        order.setStatus(CustomerOrder.Status.RETURNED);
        Payment captured = payment(order, Payment.Status.CAPTURED, "100.00");
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(captured));
        when(paymentGateway.refund(eq(captured), any(BigDecimal.class), anyString()))
                .thenReturn(new RefundResult("rf_1", true, "ok"));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("REFUNDED", null, null, null));

        assertThat(response.status()).isEqualTo("REFUNDED");
        assertThat(response.paymentStatus()).isEqualTo("REFUNDED");
        assertThat(captured.getStatus()).isEqualTo(Payment.Status.REFUNDED);
        assertThat(captured.getRefundedAmount()).isEqualByComparingTo("100.00");
        verify(paymentGateway).refund(eq(captured), eq(new BigDecimal("100.00")),
                eq("refund:" + captured.getId() + ":100.00"));
    }

    @Test
    void adminUpdateStatusRefundFailsWithoutCapturedPayment() {
        order.setStatus(CustomerOrder.Status.RETURNED);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of());

        Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("REFUNDED", null, null, null)));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("PAYMENT_NOT_CAPTURED");
        assertThat(order.getStatus()).isEqualTo(CustomerOrder.Status.RETURNED);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void adminUpdateStatusRefundPropagatesProviderFailure() {
        order.setStatus(CustomerOrder.Status.RETURNED);
        Payment captured = payment(order, Payment.Status.CAPTURED, "100.00");
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(captured));
        when(paymentGateway.refund(eq(captured), any(BigDecimal.class), anyString()))
                .thenReturn(new RefundResult(null, false, "gateway down"));

        Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("REFUNDED", null, null, null)));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("REFUND_FAILED");
        assertThat(captured.getStatus()).isEqualTo(Payment.Status.CAPTURED);
        verify(paymentRepository, never()).save(any());
    }

    @Test
    void adminUpdateStatusCancellingProcessingOrderRefundsAndRestocks() {
        order.setStatus(CustomerOrder.Status.PROCESSING);
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 1);
        Payment captured = payment(order, Payment.Status.CAPTURED, "100.00");
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PAID);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(captured));
        when(paymentGateway.refund(eq(captured), any(BigDecimal.class), anyString()))
                .thenReturn(new RefundResult("rf_2", true, "ok"));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("CANCELLED", null, null, "Fraud review"));

        assertThat(response.status()).isEqualTo("CANCELLED");
        assertThat(response.paymentStatus()).isEqualTo("REFUNDED");
        assertThat(order.getCancelledAt()).isNotNull();
        verify(inventoryRepository).restock(item.getVariant().getId(), 1);
        verify(paymentGateway).refund(eq(captured), any(BigDecimal.class), eq("refund:" + captured.getId() + ":100.00"));
        assertThat(captured.getStatus()).isEqualTo(Payment.Status.REFUNDED);
    }

    @Test
    void adminUpdateStatusCancellingPendingOrderReleasesReservations() {
        order.setStatus(CustomerOrder.Status.PENDING_PAYMENT);
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 3);
        order.setCouponCode("SAVE10");
        Payment pending = payment(order, Payment.Status.PENDING, "100.00");
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(pending));
        when(couponRepository.findByCodeIgnoreCase("SAVE10")).thenReturn(Optional.of(coupon("SAVE10")));

        OrderResponse response = service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("CANCELLED", null, null, "Customer request"));

        assertThat(response.status()).isEqualTo("CANCELLED");
        assertThat(order.getPaymentStatus()).isEqualTo(CustomerOrder.PaymentStatus.FAILED);
        verify(inventoryRepository).releaseReserved(item.getVariant().getId(), 3);
        verify(couponRepository).decrementUsage(any());
        assertThat(pending.getStatus()).isEqualTo(Payment.Status.FAILED);
        assertThat(pending.getFailureReason()).isEqualTo("Customer request");
    }

    @Test
    void adminUpdateStatusRejectsCancellingDeliveredOrder() {
        order.setStatus(CustomerOrder.Status.DELIVERED);
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.of(order));

        Throwable thrown = catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("CANCELLED", null, null, null)));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_TRANSITION");
    }

    @Test
    void adminUpdateStatusRejectsUnknownOrder() {
        when(orderRepository.findByIdForUpdate(order.getId())).thenReturn(Optional.empty());

        assertThat(catchThrowable(() -> service.adminUpdateStatus(order.getId(),
                new AdminOrderStatusRequest("PROCESSING", null, null, null))))
                .isInstanceOf(NotFoundException.class);
    }

    // ---------- reads / mappings ----------

    @Test
    void getForUserReturnsMappedOrderForOwner() {
        when(orderRepository.findByIdAndUserId(order.getId(), userId)).thenReturn(Optional.of(order));

        OrderResponse response = service.getForUser(userId, order.getId());

        assertThat(response.id()).isEqualTo(order.getId());
        assertThat(response.orderNumber()).isEqualTo("VY-ORDER001");
        assertThat(response.userId()).isEqualTo(userId);
        assertThat(response.items()).isEmpty();
        assertThat(response.shipment()).isNull();
    }

    @Test
    void getForUserRejectsUnknownOrder() {
        when(orderRepository.findByIdAndUserId(order.getId(), userId)).thenReturn(Optional.empty());

        assertThat(catchThrowable(() -> service.getForUser(userId, order.getId())))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void adminGetReturnsOrderOrNotFound() {
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));
        assertThat(service.adminGet(order.getId()).id()).isEqualTo(order.getId());

        when(orderRepository.findById(order.getId())).thenReturn(Optional.empty());
        assertThat(catchThrowable(() -> service.adminGet(order.getId())))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void listForUserMapsItemsAndSummaries() {
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 2);
        item.setProductName("Wool Coat");
        item.setImageUrl("https://img/coat.jpg");
        item.setLineTotal(new BigDecimal("200.00"));
        when(orderRepository.findByUserIdOrderByCreatedAtDesc(userId)).thenReturn(List.of(order));

        var summaries = service.listForUser(userId);

        assertThat(summaries).hasSize(1);
        assertThat(summaries.get(0).itemCount()).isEqualTo(2);
        assertThat(summaries.get(0).firstItemName()).isEqualTo("Wool Coat");
        assertThat(summaries.get(0).total()).isEqualByComparingTo("100.00");
    }

    @Test
    void toResponseMapsItemsPaymentsAndShipment() {
        OrderItem item = addItemOrderItem(order, UUID.randomUUID(), 2);
        item.setId(UUID.randomUUID());
        item.setProductName("Wool Coat");
        item.setProductSlug("wool-coat");
        item.setLineTotal(new BigDecimal("200.00"));
        Payment p = payment(order, Payment.Status.CAPTURED, "100.00");
        Shipment shipment = new Shipment();
        shipment.setCarrier("DHL");
        shipment.setTrackingNumber("TRK");
        shipment.setStatus(Shipment.Status.SHIPPED);
        order.setShipment(shipment);
        when(paymentRepository.findByOrderIdOrderByCreatedAtDesc(order.getId())).thenReturn(List.of(p));

        OrderResponse response = service.toResponse(order);

        assertThat(response.items()).hasSize(1);
        assertThat(response.items().get(0).productId()).isEqualTo(item.getProduct().getId());
        assertThat(response.payments()).hasSize(1);
        assertThat(response.payments().get(0).status()).isEqualTo("CAPTURED");
        assertThat(response.shipment().carrier()).isEqualTo("DHL");
        assertThat(response.shipment().status()).isEqualTo("SHIPPED");
    }

    // ---------- helpers ----------

    private CustomerOrder order(CustomerOrder.Status status, CustomerOrder.PaymentStatus paymentStatus) {
        CustomerOrder created = new CustomerOrder();
        created.setId(UUID.randomUUID());
        created.setOrderNumber("VY-ORDER001");
        User user = new User();
        user.setId(userId);
        user.setEmail("ada@example.com");
        created.setUser(user);
        created.setStatus(status);
        created.setPaymentStatus(paymentStatus);
        created.setCurrency("USD");
        created.setSubtotal(new BigDecimal("100.00"));
        created.setDiscount(BigDecimal.ZERO);
        created.setShipping(BigDecimal.ZERO);
        created.setTax(BigDecimal.ZERO);
        created.setTotal(new BigDecimal("100.00"));
        created.setShippingMethod("STANDARD");
        created.setShippingName("Standard delivery");
        created.setPaymentMethod("CARD_DEMO");
        created.setCustomerEmail("ada@example.com");
        created.setCustomerName("Ada Lovelace");
        created.setCustomerPhone("555-0100");
        created.setShippingLine1("1 Main St");
        created.setShippingCity("London");
        created.setShippingState("LN");
        created.setShippingPostalCode("SW1A");
        created.setShippingCountry("UK");
        created.setPlacedAt(Instant.now());
        return created;
    }

    private Payment payment(CustomerOrder owner, Payment.Status status, String amount) {
        Payment created = new Payment();
        created.setId(UUID.randomUUID());
        created.setOrder(owner);
        created.setProvider("razorpay");
        created.setProviderOrderId("po_" + created.getId());
        created.setStatus(status);
        created.setAmount(new BigDecimal(amount));
        created.setCurrency("USD");
        created.setRefundedAmount(BigDecimal.ZERO);
        created.setCreatedAt(Instant.now());
        created.setUpdatedAt(Instant.now());
        return created;
    }

    private OrderItem addItemOrderItem(CustomerOrder order, UUID variantId, int quantity) {
        Product product = new Product();
        product.setId(UUID.randomUUID());
        ProductVariant variant = new ProductVariant();
        variant.setId(variantId);
        OrderItem item = new OrderItem();
        item.setId(UUID.randomUUID());
        item.setOrder(order);
        item.setProduct(product);
        item.setVariant(variant);
        item.setProductName("Test product");
        item.setProductSlug("test-product");
        item.setSku("VY-TEST");
        item.setUnitPrice(new BigDecimal("100.00"));
        item.setQuantity(quantity);
        item.setLineTotal(new BigDecimal("100.00").multiply(BigDecimal.valueOf(quantity)));
        order.addItem(item);
        return item;
    }

    private Coupon coupon(String code) {        Coupon coupon = new Coupon();
        coupon.setId(UUID.randomUUID());
        coupon.setCode(code);
        coupon.setType(Coupon.Type.PERCENT);
        coupon.setValue(new BigDecimal("10"));
        coupon.setMinSubtotal(BigDecimal.ZERO);
        coupon.setLabel("Save 10");
        coupon.setActive(true);
        return coupon;
    }
}
