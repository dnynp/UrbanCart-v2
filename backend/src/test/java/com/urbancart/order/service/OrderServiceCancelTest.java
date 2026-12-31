package com.urbancart.order.service;

import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.payment.gateway.PaymentGateway;
import com.urbancart.payment.repository.PaymentRepository;
import com.urbancart.shipment.repository.ShipmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceCancelTest {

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

    @InjectMocks
    private OrderService orderService;

    private static CustomerOrder order(CustomerOrder.Status status) {
        CustomerOrder order = new CustomerOrder();
        order.setId(UUID.randomUUID());
        order.setOrderNumber("VY-TEST0001");
        order.setStatus(status);
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PENDING);
        return order;
    }

    @Test
    void missingOrderIsReportedAsNotFound() {
        UUID userId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        when(orderRepository.findByIdAndUserIdForUpdate(orderId, userId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancelByUser(userId, orderId))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void paidOrdersCannotBeCancelledOnline() {
        CustomerOrder paid = order(CustomerOrder.Status.PAID);
        when(orderRepository.findByIdAndUserIdForUpdate(paid.getId(), null)).thenReturn(Optional.of(paid));

        assertThatThrownBy(() -> orderService.cancelByUser(null, paid.getId()))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("can no longer be cancelled");
    }

    @Test
    void shippedOrdersCannotBeCancelledOnline() {
        CustomerOrder shipped = order(CustomerOrder.Status.SHIPPED);
        when(orderRepository.findByIdAndUserIdForUpdate(shipped.getId(), null)).thenReturn(Optional.of(shipped));

        assertThatThrownBy(() -> orderService.cancelByUser(null, shipped.getId()))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void deliveredOrdersCannotBeCancelledOnline() {
        CustomerOrder delivered = order(CustomerOrder.Status.DELIVERED);
        when(orderRepository.findByIdAndUserIdForUpdate(delivered.getId(), null)).thenReturn(Optional.of(delivered));

        assertThatThrownBy(() -> orderService.cancelByUser(null, delivered.getId()))
                .isInstanceOf(ConflictException.class);
    }
}
