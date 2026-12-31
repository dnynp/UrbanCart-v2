package com.urbancart.admin.service;

import com.urbancart.admin.dto.AdminDtos.DashboardResponse;
import com.urbancart.admin.dto.AdminDtos.StatusCount;
import com.urbancart.admin.dto.AdminDtos.TopProduct;
import com.urbancart.brand.repository.BrandRepository;
import com.urbancart.category.repository.CategoryRepository;
import com.urbancart.config.AppProperties;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.order.service.OrderService;
import com.urbancart.product.repository.ProductRepository;
import com.urbancart.review.entity.Review;
import com.urbancart.review.repository.ReviewRepository;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class DashboardService {
    private static final Set<CustomerOrder.Status> REVENUE_STATUSES = EnumSet.of(
            CustomerOrder.Status.PAID, CustomerOrder.Status.PROCESSING, CustomerOrder.Status.SHIPPED,
            CustomerOrder.Status.DELIVERED);

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final ReviewRepository reviewRepository;
    private final OrderService orderService;
    private final AppProperties properties;
    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;

    @Transactional(readOnly = true)
    public DashboardResponse dashboard() {
        BigDecimal revenue = orderRepository.sumRevenueForStatuses(REVENUE_STATUSES);
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (CustomerOrder.Status status : CustomerOrder.Status.values()) byStatus.put(status.name(), 0L);
        for (Object[] row : orderRepository.countGroupedByStatus()) {
            byStatus.put(((CustomerOrder.Status) row[0]).name(), (Long) row[1]);
        }
        List<StatusCount> statusCounts = new ArrayList<>();
        byStatus.forEach((status, count) -> statusCounts.add(new StatusCount(status, count)));
        List<TopProduct> top = orderRepository.topProducts(REVENUE_STATUSES, PageRequest.of(0, 5)).stream()
                .map(row -> new TopProduct((String) row[0], ((Number) row[1]).longValue())).toList();
        Map<String, Object> catalog = new LinkedHashMap<>();
        catalog.put("categories", categoryRepository.count());
        catalog.put("brands", brandRepository.count());
        return new DashboardResponse(
                revenue == null ? BigDecimal.ZERO : revenue,
                orderRepository.count(),
                userRepository.countByRole_NameAndStatus("CUSTOMER", User.Status.ACTIVE),
                productRepository.countByActiveTrue(),
                inventoryRepository.countLowStock(properties.getCommerce().getLowStockThreshold()),
                reviewRepository.countByStatus(Review.Status.PENDING),
                statusCounts,
                orderRepository.findAll(PageRequest.of(0, 5,
                        org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Order.desc("createdAt"))))
                        .map(orderService::toSummary).getContent(),
                top,
                catalog,
                Instant.now());
    }
}
