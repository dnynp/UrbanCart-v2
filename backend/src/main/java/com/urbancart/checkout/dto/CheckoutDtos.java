package com.urbancart.checkout.dto;

import com.urbancart.product.dto.ProductDtos.ProductSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CheckoutDtos {
    private CheckoutDtos() {
    }

    public record LineRequest(@NotNull UUID variantId, @NotNull @Min(1) @Max(10) Integer quantity) {
    }

    public record ShippingAddressInput(
            @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @Size(max = 100) String city,
            @Size(max = 100) String state,
            @Size(max = 24) String postalCode,
            @Size(max = 80) String country
    ) {
    }

    public record CheckoutRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 80) String firstName,
            @NotBlank @Size(max = 80) String lastName,
            @NotBlank @Size(max = 32) @Pattern(regexp = "^[+0-9()\\-\\s]{7,32}$", message = "Enter a valid phone number") String phone,
            UUID addressId,
            @Valid ShippingAddressInput shippingAddress,
            @NotBlank @Pattern(regexp = "(?i)^(standard|express)$", message = "Shipping method must be standard or express") String shippingMethod,
            @Size(max = 40) String couponCode,
            @NotBlank @Pattern(regexp = "(?i)^(upi|card|netbanking|cash-on-delivery|cod|wallet|demo-card|demo-wallet)$",
                    message = "Choose a supported payment method") String paymentMethod,
            @Size(max = 500) String notes,
            @Valid @Size(max = 50) List<LineRequest> items
    ) {
    }

    public record CheckoutSummaryRequest(
            @Valid @Size(max = 50) List<LineRequest> items,
            @Size(max = 40) String couponCode,
            @Pattern(regexp = "(?i)^(standard|express)$", message = "Shipping method must be standard or express") String shippingMethod
    ) {
    }

    public record CheckoutLineResponse(
            UUID variantId, UUID productId, String productName, String productSlug, String image, String sku,
            String color, String size, BigDecimal unitPrice, int quantity, BigDecimal lineTotal,
            int availableStock, String availability
    ) {
    }

    public record CheckoutSummaryResponse(
            List<CheckoutLineResponse> lines,
            String couponCode,
            String couponMessage,
            String shippingMethod,
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal shipping,
            BigDecimal tax,
            BigDecimal total,
            int itemCount,
            boolean freeShipping,
            BigDecimal freeShippingRemaining
    ) {
    }

    public record CheckoutResponse(
            UUID orderId, String orderNumber, String status, String paymentStatus, String currency,
            BigDecimal subtotal, BigDecimal discount, BigDecimal shipping, BigDecimal tax, BigDecimal total,
            String couponCode, String shippingMethod, Instant placedAt
    ) {
    }

    public record OrderItemResponse(
            UUID id, UUID productId, UUID variantId, String productName, String productSlug, String image,
            String sku, String color, String size, BigDecimal unitPrice, int quantity, BigDecimal lineTotal
    ) {
    }

    public record ShipmentResponse(
            String carrier, String trackingNumber, String status, Instant shippedAt, Instant deliveredAt
    ) {
    }

    public record PaymentSummary(
            UUID id, String provider, String providerOrderId, String providerPaymentId, String status,
            BigDecimal amount, String currency, String failureReason, BigDecimal refundedAmount,
            boolean signatureVerified, Instant createdAt, Instant updatedAt
    ) {
    }

    public record OrderResponse(
            UUID id, String orderNumber, UUID userId, String status, String paymentStatus, String currency,
            String customerEmail, String customerName, String customerPhone,
            String shippingLine1, String shippingLine2, String shippingCity, String shippingState,
            String shippingPostalCode, String shippingCountry,
            String shippingMethod, String shippingName, String paymentMethod, String couponCode, String notes,
            BigDecimal subtotal, BigDecimal discount, BigDecimal shipping, BigDecimal tax, BigDecimal total,
            List<OrderItemResponse> items, List<PaymentSummary> payments, ShipmentResponse shipment,
            Instant placedAt, Instant paidAt, Instant cancelledAt, Instant createdAt, Instant updatedAt
    ) {
    }

    public record OrderSummaryResponse(
            UUID id, String orderNumber, String status, String paymentStatus, int itemCount, String currency,
            BigDecimal total, String firstItemName, String firstItemImage, Instant placedAt, Instant createdAt
    ) {
    }

    public record AdminOrderStatusRequest(
            @NotBlank String status,
            @Size(max = 80) String carrier,
            @Size(max = 120) String trackingNumber,
            @Size(max = 500) String note
    ) {
    }
}
