package com.urbancart.admin.dto;

import com.urbancart.checkout.dto.CheckoutDtos.OrderSummaryResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AdminDtos {
    private AdminDtos() {
    }

    public record CustomerResponse(
            UUID id, String email, String firstName, String lastName, String fullName, String phone, String role,
            String status, boolean emailVerified, int failedLoginCount, Instant lockedUntil, Instant lastLoginAt,
            Instant createdAt, long orderCount, BigDecimal totalSpent
    ) {
    }

    public record CustomerStatusRequest(
            @jakarta.validation.constraints.NotBlank
            @jakarta.validation.constraints.Pattern(regexp = "(?i)^(ACTIVE|DISABLED|LOCKED)$",
                    message = "Status must be ACTIVE, DISABLED or LOCKED") String status
    ) {
    }

    public record DashboardResponse(
            BigDecimal totalRevenue, long totalOrders, long totalCustomers, long totalProducts,
            long lowStockItems, long pendingReviews, List<StatusCount> ordersByStatus,
            List<OrderSummaryResponse> recentOrders, List<TopProduct> topProducts,
            Map<String, Object> catalog, Instant generatedAt
    ) {
    }

    public record StatusCount(String status, long count) {
    }

    public record TopProduct(String name, long unitsSold) {
    }

    public record InventoryItemResponse(
            UUID variantId, String sku, UUID productId, String productName, String color, String size,
            int quantity, int reservedQuantity, int available, long version, boolean active, boolean productActive,
            boolean lowStock, Instant updatedAt
    ) {
    }

    public record InventoryAdjustRequest(
            @jakarta.validation.constraints.NotNull @jakarta.validation.constraints.Min(0)
            @jakarta.validation.constraints.Max(1000000) Integer quantity
    ) {
    }
}
