package com.urbancart.entity;

import com.urbancart.coupon.entity.Coupon;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.review.dto.ReviewDtos.ReviewResponse;
import com.urbancart.review.entity.Review;
import com.urbancart.user.entity.User;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EntityLogicTest {

    // ---------- Coupon active window ----------

    @Test
    void couponActiveOnlyWhenEnabledAndWithinWindow() {
        Instant now = Instant.now();
        Coupon coupon = new Coupon();
        coupon.setActive(true);

        assertThat(coupon.isCurrentlyActive(now)).isTrue();

        coupon.setStartsAt(now.plusSeconds(60));
        assertThat(coupon.isCurrentlyActive(now)).isFalse();
        coupon.setStartsAt(now.minusSeconds(60));
        assertThat(coupon.isCurrentlyActive(now)).isTrue();

        coupon.setExpiresAt(now.minusSeconds(1));
        assertThat(coupon.isCurrentlyActive(now)).isFalse();
        coupon.setExpiresAt(now.plusSeconds(1));
        assertThat(coupon.isCurrentlyActive(now)).isTrue();

        coupon.setActive(false);
        assertThat(coupon.isCurrentlyActive(now)).isFalse();
    }

    @Test
    void couponUsageLimitEnforced() {
        Instant now = Instant.now();
        Coupon coupon = new Coupon();
        coupon.setActive(true);
        coupon.setUsageLimit(2);

        coupon.setUsedCount(1);
        assertThat(coupon.isCurrentlyActive(now)).isTrue();
        coupon.setUsedCount(2);
        assertThat(coupon.isCurrentlyActive(now)).isFalse();
        coupon.setUsageLimit(null);
        assertThat(coupon.isCurrentlyActive(now)).isTrue();
    }

    // ---------- CustomerOrder state machine ----------

    @Test
    void transitionsMatchDocumentedStateMachine() {
        Map<CustomerOrder.Status, Set<CustomerOrder.Status>> expected = new EnumMap<>(CustomerOrder.Status.class);
        expected.put(CustomerOrder.Status.PENDING_PAYMENT,
                EnumSet.of(CustomerOrder.Status.PAID, CustomerOrder.Status.CANCELLED, CustomerOrder.Status.PAYMENT_FAILED));
        expected.put(CustomerOrder.Status.PAYMENT_FAILED,
                EnumSet.of(CustomerOrder.Status.PAID, CustomerOrder.Status.CANCELLED));
        expected.put(CustomerOrder.Status.PAID,
                EnumSet.of(CustomerOrder.Status.PROCESSING, CustomerOrder.Status.CANCELLED));
        expected.put(CustomerOrder.Status.PROCESSING,
                EnumSet.of(CustomerOrder.Status.SHIPPED, CustomerOrder.Status.CANCELLED));
        expected.put(CustomerOrder.Status.SHIPPED, EnumSet.of(CustomerOrder.Status.DELIVERED));
        expected.put(CustomerOrder.Status.DELIVERED, EnumSet.of(CustomerOrder.Status.RETURN_REQUESTED));
        expected.put(CustomerOrder.Status.RETURN_REQUESTED,
                EnumSet.of(CustomerOrder.Status.RETURNED, CustomerOrder.Status.DELIVERED));
        expected.put(CustomerOrder.Status.RETURNED, EnumSet.of(CustomerOrder.Status.REFUNDED));
        expected.put(CustomerOrder.Status.CANCELLED, EnumSet.noneOf(CustomerOrder.Status.class));
        expected.put(CustomerOrder.Status.REFUNDED, EnumSet.noneOf(CustomerOrder.Status.class));

        for (CustomerOrder.Status from : CustomerOrder.Status.values()) {
            CustomerOrder order = new CustomerOrder();
            order.setStatus(from);
            for (CustomerOrder.Status to : CustomerOrder.Status.values()) {
                boolean shouldAllow = expected.get(from).contains(to);
                assertThat(order.canTransitionTo(to))
                        .as("%s -> %s", from, to)
                        .isEqualTo(shouldAllow);
            }
        }
    }

    @Test
    void terminalStates() {
        CustomerOrder order = new CustomerOrder();
        order.setStatus(CustomerOrder.Status.CANCELLED);
        assertThat(order.isTerminal()).isTrue();
        order.setStatus(CustomerOrder.Status.REFUNDED);
        assertThat(order.isTerminal()).isTrue();
        for (CustomerOrder.Status status : CustomerOrder.Status.values()) {
            if (status == CustomerOrder.Status.CANCELLED || status == CustomerOrder.Status.REFUNDED) continue;
            order.setStatus(status);
            assertThat(order.isTerminal()).as("%s", status).isFalse();
        }
    }

    @Test
    void addItemLinksBothSidesOfRelationship() {
        CustomerOrder order = new CustomerOrder();
        OrderItem item = new OrderItem();

        order.addItem(item);

        assertThat(order.getItems()).containsExactly(item);
        assertThat(item.getOrder()).isSameAs(order);
    }

    @Test
    void unknownInitialStatusCannotTransition() {
        CustomerOrder order = new CustomerOrder();
        order.setStatus(null);
        assertThat(order.canTransitionTo(CustomerOrder.Status.PAID)).isFalse();
    }

    // ---------- Inventory / Variant / User / ReviewResponse ----------

    @Test
    void inventoryAvailableNeverNegative() {
        Inventory inventory = new Inventory();
        inventory.setQuantity(10);
        inventory.setReservedQuantity(4);
        assertThat(inventory.available()).isEqualTo(6);

        inventory.setReservedQuantity(15);
        assertThat(inventory.available()).isZero();

        inventory.setQuantity(0);
        inventory.setReservedQuantity(0);
        assertThat(inventory.available()).isZero();
    }

    @Test
    void variantEffectivePricePrefersOverride() {
        ProductVariant variant = new ProductVariant();
        assertThat(variant.effectivePrice(new BigDecimal("99.00"))).isEqualByComparingTo("99.00");

        variant.setPriceOverride(new BigDecimal("79.50"));
        assertThat(variant.effectivePrice(new BigDecimal("99.00"))).isEqualByComparingTo("79.50");
    }

    @Test
    void userFullNameTrims() {
        User user = new User();
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        assertThat(user.fullName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void reviewResponseBuildsAuthorInitialsAndFallback() {
        User user = new User();
        user.setId(UUID.randomUUID());
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        ProductVariant variantProduct = new ProductVariant();
        com.urbancart.product.entity.Product product = new com.urbancart.product.entity.Product();
        product.setId(UUID.randomUUID());
        product.setName("Coat");
        variantProduct.setProduct(product);

        Review review = new Review();
        review.setId(UUID.randomUUID());
        review.setProduct(product);
        review.setUser(user);
        review.setRating(4);
        review.setTitle("Great");
        review.setBody("Really nice coat.");
        review.setVerifiedPurchase(true);
        review.setStatus(Review.Status.APPROVED);

        ReviewResponse response = ReviewResponse.from(review);

        assertThat(response.authorName()).isEqualTo("Ada L.");
        assertThat(response.productId()).isEqualTo(product.getId());
        assertThat(response.status()).isEqualTo("APPROVED");
        assertThat(response.verifiedPurchase()).isTrue();

        user.setFirstName(null);
        user.setLastName(null);
        assertThat(ReviewResponse.from(review).authorName()).isEqualTo("UrbanCart customer");
    }
}
