package com.urbancart.order.repository;

import com.urbancart.order.entity.CustomerOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<CustomerOrder, UUID>, JpaSpecificationExecutor<CustomerOrder> {
    Optional<CustomerOrder> findByIdAndUserId(UUID id, UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id")
    Optional<CustomerOrder> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CustomerOrder o where o.id = :id and o.user.id = :userId")
    Optional<CustomerOrder> findByIdAndUserIdForUpdate(@Param("id") UUID id, @Param("userId") UUID userId);

    Optional<CustomerOrder> findByOrderNumber(String orderNumber);

    Optional<CustomerOrder> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    List<CustomerOrder> findByUserIdOrderByCreatedAtDesc(UUID userId);

    org.springframework.data.domain.Page<CustomerOrder> findByUserId(UUID userId, org.springframework.data.domain.Pageable pageable);

    List<CustomerOrder> findByStatusInAndCreatedAtAfter(Collection<CustomerOrder.Status> statuses, Instant since);

    long countByStatus(CustomerOrder.Status status);

    long countByUserId(UUID userId);

    @Query("select coalesce(sum(o.total), 0) from CustomerOrder o where o.user.id = :userId and o.status in :statuses")
    BigDecimal sumSpendByUser(@Param("userId") UUID userId, @Param("statuses") Collection<CustomerOrder.Status> statuses);

    @Query("select count(i) from OrderItem i join i.order o where o.user.id = :userId and i.product.id = :productId and o.status in :statuses")
    long countPurchasedByUser(@Param("userId") UUID userId, @Param("productId") UUID productId,
                              @Param("statuses") Collection<CustomerOrder.Status> statuses);

    @Query("select i.productName, coalesce(sum(i.quantity), 0) from OrderItem i join i.order o where o.status in :statuses group by i.productName order by sum(i.quantity) desc")
    List<Object[]> topProducts(@Param("statuses") Collection<CustomerOrder.Status> statuses, org.springframework.data.domain.Pageable pageable);

    long countByStatusIn(Collection<CustomerOrder.Status> statuses);

    @Query("select coalesce(sum(o.total), 0) from CustomerOrder o where o.status in :statuses")
    BigDecimal sumRevenueForStatuses(@Param("statuses") Collection<CustomerOrder.Status> statuses);

    @Query("select coalesce(sum(i.quantity), 0) from OrderItem i join i.order o where o.status in :statuses and i.product.id = :productId")
    long sumPurchasedQuantity(@Param("productId") UUID productId, @Param("statuses") Collection<CustomerOrder.Status> statuses);

    @Query("select o.status, count(o) from CustomerOrder o group by o.status")
    List<Object[]> countGroupedByStatus();

    @Query("select o from CustomerOrder o where o.status = :status and o.createdAt < :cutoff")
    List<CustomerOrder> findStaleByStatus(@Param("status") CustomerOrder.Status status, @Param("cutoff") Instant cutoff);
}
