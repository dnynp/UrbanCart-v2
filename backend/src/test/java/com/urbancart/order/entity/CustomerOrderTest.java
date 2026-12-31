package com.urbancart.order.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerOrderTest {

    private static CustomerOrder withStatus(CustomerOrder.Status status) {
        CustomerOrder order = new CustomerOrder();
        order.setStatus(status);
        return order;
    }

    @Test
    void allowsTheExpectedForwardTransitions() {
        assertThat(withStatus(CustomerOrder.Status.PENDING_PAYMENT)
                .canTransitionTo(CustomerOrder.Status.PAID)).isTrue();
        assertThat(withStatus(CustomerOrder.Status.PAID)
                .canTransitionTo(CustomerOrder.Status.PROCESSING)).isTrue();
        assertThat(withStatus(CustomerOrder.Status.PROCESSING)
                .canTransitionTo(CustomerOrder.Status.SHIPPED)).isTrue();
        assertThat(withStatus(CustomerOrder.Status.SHIPPED)
                .canTransitionTo(CustomerOrder.Status.DELIVERED)).isTrue();
        assertThat(withStatus(CustomerOrder.Status.DELIVERED)
                .canTransitionTo(CustomerOrder.Status.RETURN_REQUESTED)).isTrue();
        assertThat(withStatus(CustomerOrder.Status.RETURNED)
                .canTransitionTo(CustomerOrder.Status.REFUNDED)).isTrue();
    }

    @Test
    void forbidsSkippingOrReversingStates() {
        assertThat(withStatus(CustomerOrder.Status.PENDING_PAYMENT)
                .canTransitionTo(CustomerOrder.Status.SHIPPED)).isFalse();
        assertThat(withStatus(CustomerOrder.Status.SHIPPED)
                .canTransitionTo(CustomerOrder.Status.PAID)).isFalse();
        assertThat(withStatus(CustomerOrder.Status.DELIVERED)
                .canTransitionTo(CustomerOrder.Status.CANCELLED)).isFalse();
        assertThat(withStatus(CustomerOrder.Status.CANCELLED)
                .canTransitionTo(CustomerOrder.Status.PAID)).isFalse();
    }

    @Test
    void terminalStatesHaveNoOutgoingTransitions() {
        assertThat(CustomerOrder.TRANSITIONS.get(CustomerOrder.Status.CANCELLED)).isEmpty();
        assertThat(CustomerOrder.TRANSITIONS.get(CustomerOrder.Status.REFUNDED)).isEmpty();
        assertThat(withStatus(CustomerOrder.Status.CANCELLED).isTerminal()).isTrue();
        assertThat(withStatus(CustomerOrder.Status.REFUNDED).isTerminal()).isTrue();
        assertThat(withStatus(CustomerOrder.Status.PAID).isTerminal()).isFalse();
    }
}
