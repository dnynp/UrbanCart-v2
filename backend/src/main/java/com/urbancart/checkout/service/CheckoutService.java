package com.urbancart.checkout.service;

import com.urbancart.cart.entity.Cart;
import com.urbancart.cart.repository.CartItemRepository;
import com.urbancart.cart.repository.CartRepository;
import com.urbancart.checkout.dto.CheckoutDtos.*;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.service.PricingService;
import com.urbancart.common.service.PricingService.PriceBreakdown;
import com.urbancart.common.util.Money;
import com.urbancart.config.AppProperties;
import com.urbancart.coupon.entity.Coupon;
import com.urbancart.coupon.repository.CouponRepository;
import com.urbancart.coupon.service.CouponService;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.entity.OrderItem;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.product.repository.ProductVariantRepository;
import com.urbancart.user.entity.Address;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import com.urbancart.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Orchestrates checkout: validates the bag against authoritative server data,
 * prices the order, atomically reserves inventory, applies coupon usage and
 * creates the order in PENDING_PAYMENT state. Payment capture happens later.
 */
@Service
@RequiredArgsConstructor
public class CheckoutService {
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductVariantRepository variantRepository;
    private final InventoryRepository inventoryRepository;
    private final CouponRepository couponRepository;
    private final CouponService couponService;
    private final PricingService pricingService;
    private final UserRepository userRepository;
    private final UserService userService;
    private final OrderRepository orderRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;

    private final ConcurrentHashMap<UUID, ReentrantLock> userLocks = new ConcurrentHashMap<>();

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public CheckoutSummaryResponse summary(UUID userId, CheckoutSummaryRequest request) {
        List<ResolvedLine> resolved = resolveLines(userId, request.items(), false);
        String couponCode = request.couponCode();
        if (couponCode == null || couponCode.isBlank()) {
            couponCode = cartRepository.findByUserId(userId).map(Cart::getCouponCode).orElse(null);
        }
        String method = request.shippingMethod() == null ? "standard" : request.shippingMethod();
        return buildSummary(resolved, couponCode, method);
    }

    /**
     * @param idempotencyKey optional client key; repeated calls with the same
     *                       key and user return the original order unchanged.
     */
    public CheckoutResponse placeOrder(UUID userId, CheckoutRequest request, String idempotencyKey) {
        String key = idempotencyKey == null || idempotencyKey.isBlank() ? null
                : idempotencyKey.trim().substring(0, Math.min(80, idempotencyKey.trim().length()));
        ReentrantLock lock = userLocks.computeIfAbsent(userId, id -> new ReentrantLock());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> doPlaceOrder(userId, request, key));
        } finally {
            lock.unlock();
            if (!lock.hasQueuedThreads()) userLocks.remove(userId, lock);
        }
    }

    private CheckoutResponse doPlaceOrder(UUID userId, CheckoutRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<CustomerOrder> replay = orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (replay.isPresent()) return toCheckoutResponse(replay.get());
        }
        boolean fromCart = request.items() == null || request.items().isEmpty();
        List<ResolvedLine> lines = resolveLines(userId, request.items(), true);
        if (lines.isEmpty()) throw new BadRequestException("CART_EMPTY", "Your bag is empty.");
        for (ResolvedLine line : lines) {
            if (!line.available()) throw new ConflictException("INSUFFICIENT_STOCK", line.availability());
        }

        BigDecimal subtotal = lines.stream().map(ResolvedLine::lineTotal).reduce(BigDecimal.ZERO, Money::add);
        Cart cart = fromCart ? cartRepository.findByUserIdForUpdate(userId).orElse(null) : null;
        String rawCoupon = request.couponCode();
        boolean explicitCoupon = rawCoupon != null && !rawCoupon.isBlank();
        if (!explicitCoupon && cart != null) rawCoupon = cart.getCouponCode();
        PriceBreakdown pricing = pricingService.calculate(subtotal, rawCoupon, request.shippingMethod());
        if (explicitCoupon && pricing.couponCode() == null) {
            CouponValidation validation = couponService.validate(rawCoupon, subtotal);
            throw new BadRequestException("COUPON_INVALID", validation.message());
        }

        User user = userRepository.findById(userId).orElseThrow(() -> new BadRequestException("USER_NOT_FOUND", "User not found."));
        Address sourceAddress = null;
        if (request.addressId() != null) {
            sourceAddress = userService.requireOwnedAddress(userId, request.addressId());
        } else {
            ShippingAddressInput input = request.shippingAddress();
            if (input == null || isBlank(input.line1()) || isBlank(input.city()) || isBlank(input.state())
                    || isBlank(input.postalCode()) || isBlank(input.country())) {
                throw new BadRequestException("ADDRESS_REQUIRED", "Choose a saved address or provide a complete shipping address.");
            }
        }

        CustomerOrder order = new CustomerOrder();
        order.setOrderNumber(generateOrderNumber());
        order.setUser(user);
        order.setStatus(CustomerOrder.Status.PENDING_PAYMENT);
        order.setPaymentStatus(CustomerOrder.PaymentStatus.PENDING);
        order.setCurrency(properties.getCommerce().getCurrency());
        order.setSubtotal(pricing.subtotal());
        order.setDiscount(pricing.discount());
        order.setShipping(pricing.shipping());
        order.setTax(pricing.tax());
        order.setTotal(pricing.total());
        order.setCouponCode(pricing.couponCode());
        boolean express = "express".equals(pricing.shippingMethod());
        order.setShippingMethod(express ? "EXPRESS" : "STANDARD");
        order.setShippingName(express ? "Express delivery" : "Standard delivery");
        order.setPaymentMethod(normalizePaymentMethod(request.paymentMethod()));
        order.setCustomerEmail(request.email().trim().toLowerCase());
        order.setCustomerName((request.firstName().trim() + " " + request.lastName().trim()).trim());
        order.setCustomerPhone(request.phone().trim());
        order.setNotes(request.notes() == null || request.notes().isBlank() ? null : request.notes().trim());
        order.setIdempotencyKey(idempotencyKey);
        if (sourceAddress != null) {
            order.setShippingLine1(sourceAddress.getLine1());
            order.setShippingLine2(sourceAddress.getLine2());
            order.setShippingCity(sourceAddress.getCity());
            order.setShippingState(sourceAddress.getState());
            order.setShippingPostalCode(sourceAddress.getPostalCode());
            order.setShippingCountry(sourceAddress.getCountry());
        } else {
            ShippingAddressInput input = request.shippingAddress();
            order.setShippingLine1(input.line1().trim());
            order.setShippingLine2(isBlank(input.line2()) ? null : input.line2().trim());
            order.setShippingCity(input.city().trim());
            order.setShippingState(input.state().trim());
            order.setShippingPostalCode(input.postalCode().trim());
            order.setShippingCountry(input.country().trim());
        }
        for (ResolvedLine line : lines) {
            ProductVariant variant = line.variant();
            Product product = variant.getProduct();
            OrderItem item = new OrderItem();
            item.setProduct(product);
            item.setVariant(variant);
            item.setProductName(product.getName());
            item.setProductSlug(product.getSlug());
            item.setImageUrl(product.getImages().isEmpty() ? null : product.getImages().get(0).getUrl());
            item.setSku(variant.getSku());
            item.setColor(variant.getColor());
            item.setSize(variant.getSize());
            item.setUnitPrice(line.unitPrice());
            item.setQuantity(line.quantity());
            item.setLineTotal(line.lineTotal());
            order.addItem(item);
        }
        order = orderRepository.saveAndFlush(order);

        if (pricing.couponCode() != null) {
            Coupon coupon = couponRepository.findByCodeIgnoreCase(pricing.couponCode()).orElse(null);
            if (coupon == null || couponRepository.incrementUsage(coupon.getId()) != 1) {
                throw new ConflictException("COUPON_UNAVAILABLE", "This coupon has just reached its usage limit.");
            }
        }
        for (ResolvedLine line : lines) {
            if (inventoryRepository.reserve(line.variant().getId(), line.quantity()) != 1) {
                throw new ConflictException("INSUFFICIENT_STOCK",
                        line.productName() + " no longer has enough stock. Please update your bag.");
            }
        }
        if (fromCart && cart != null) {
            cartItemRepository.deleteAllByCartId(cart.getId());
            cart.setCouponCode(null);
            cartRepository.save(cart);
        }
        outboxEventRepository.save(new OutboxEvent("ORDER", order.getId(), "ORDER_PLACED",
                Map.of("orderId", order.getId().toString(), "orderNumber", order.getOrderNumber(),
                        "userId", userId.toString(), "total", order.getTotal().toPlainString())));
        return toCheckoutResponse(order);
    }

    private CheckoutSummaryResponse buildSummary(List<ResolvedLine> lines, String couponCode, String shippingMethod) {
        BigDecimal subtotal = BigDecimal.ZERO;
        int count = 0;
        List<CheckoutLineResponse> responseLines = new ArrayList<>();
        for (ResolvedLine line : lines) {
            subtotal = Money.add(subtotal, line.lineTotal());
            count += line.quantity();
            ProductVariant variant = line.variant();
            Product product = variant.getProduct();
            responseLines.add(new CheckoutLineResponse(variant.getId(), product.getId(), product.getName(),
                    product.getSlug(), product.getImages().isEmpty() ? null : product.getImages().get(0).getUrl(),
                    variant.getSku(), variant.getColor(), variant.getSize(), line.unitPrice(), line.quantity(),
                    line.lineTotal(), line.availableStock(), line.available() ? "AVAILABLE" : line.availability()));
        }
        PriceBreakdown pricing = pricingService.calculate(subtotal, couponCode, shippingMethod);
        CouponValidation validation = couponCode == null || couponCode.isBlank()
                ? CouponValidation.invalid("") : couponService.validate(couponCode, subtotal);
        String couponMessage = validation.valid() ? validation.message()
                : (couponCode != null && !couponCode.isBlank() ? validation.message() : null);
        BigDecimal threshold = properties.getCommerce().getFreeShippingThreshold();
        BigDecimal remaining = Money.scale(threshold.subtract(pricing.discountedSubtotal()).max(BigDecimal.ZERO));
        return new CheckoutSummaryResponse(responseLines, pricing.couponCode(), couponMessage, pricing.shippingMethod(),
                pricing.subtotal(), pricing.discount(), pricing.shipping(), pricing.tax(), pricing.total(), count,
                pricing.qualifiesForFreeShipping(), remaining);
    }

    private List<ResolvedLine> resolveLines(UUID userId, List<LineRequest> requested, boolean strict) {
        List<ResolvedLine> resolved = new ArrayList<>();
        if (requested != null && !requested.isEmpty()) {
            Map<UUID, Integer> merged = new LinkedHashMap<>();
            for (LineRequest line : requested) {
                merged.merge(line.variantId(), line.quantity(), Integer::sum);
            }
            for (Map.Entry<UUID, Integer> entry : merged.entrySet()) {
                if (entry.getValue() > properties.getCommerce().getMaxLineQuantity()) {
                    throw new BadRequestException("QUANTITY_LIMIT",
                            "You can order up to " + properties.getCommerce().getMaxLineQuantity() + " of an item.");
                }
                ProductVariant variant = variantRepository.findById(entry.getKey())
                        .orElseThrow(() -> new BadRequestException("VARIANT_NOT_FOUND", "One of the selected items is no longer available."));
                resolved.add(resolve(variant, entry.getValue()));
            }
            return resolved;
        }
        Cart cart = cartRepository.findByUserId(userId).orElse(null);
        if (cart == null) return resolved;
        for (var item : cartItemRepository.findByCartId(cart.getId())) {
            resolved.add(resolve(item.getVariant(), item.getQuantity()));
        }
        return resolved;
    }

    private ResolvedLine resolve(ProductVariant variant, int quantity) {
        Product product = variant.getProduct();
        Inventory inventory = variant.getInventory();
        int available = inventory == null ? 0 : inventory.available();
        String reason = null;
        if (!product.isActive() || !variant.isActive()) reason = "This item is no longer available.";
        else if (available <= 0) reason = product.getName() + " is sold out.";
        else if (available < quantity) reason = "Only " + available + " of " + product.getName() + " are available.";
        else if (quantity > properties.getCommerce().getMaxLineQuantity()) reason = "Quantity limit exceeded for " + product.getName() + ".";
        BigDecimal unitPrice = variant.effectivePrice(product.getPrice());
        return new ResolvedLine(variant, quantity, unitPrice, Money.multiply(unitPrice, quantity), available,
                available > 0 && reason == null, reason);
    }

    private String normalizePaymentMethod(String method) {
        String value = method == null ? "" : method.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "upi" -> "UPI";
            case "netbanking" -> "NETBANKING";
            case "demo-wallet", "wallet" -> "WALLET";
            case "cash-on-delivery", "cod" -> "CASH_ON_DELIVERY";
            case "card", "demo-card" -> "CARD";
            default -> "UPI";
        };
    }

    private String generateOrderNumber() {
        for (int attempt = 0; attempt < 8; attempt++) {
            String number = Money.orderNumber();
            if (orderRepository.findByOrderNumber(number).isEmpty()) return number;
        }
        throw new IllegalStateException("Could not generate a unique order number");
    }

    private CheckoutResponse toCheckoutResponse(CustomerOrder order) {
        return new CheckoutResponse(order.getId(), order.getOrderNumber(), order.getStatus().name(),
                order.getPaymentStatus().name(), order.getCurrency(), order.getSubtotal(), order.getDiscount(),
                order.getShipping(), order.getTax(), order.getTotal(), order.getCouponCode(),
                order.getShippingMethod().toLowerCase(Locale.ROOT), order.getPlacedAt());
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private record ResolvedLine(
            ProductVariant variant, int quantity, BigDecimal unitPrice, BigDecimal lineTotal,
            int availableStock, boolean available, String availability
    ) {
        String productName() {
            return variant.getProduct().getName();
        }
    }
}
