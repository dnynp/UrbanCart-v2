package com.urbancart.coupon.repository;

import com.urbancart.coupon.entity.Coupon;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface CouponRepository extends JpaRepository<Coupon, UUID> {
    Optional<Coupon> findByCodeIgnoreCase(String code);

    boolean existsByCodeIgnoreCase(String code);

    @Modifying(flushAutomatically = true)
    @Query("update Coupon c set c.usedCount = c.usedCount + 1, c.version = c.version + 1 where c.id = :id and (c.usageLimit is null or c.usedCount < c.usageLimit)")
    int incrementUsage(@Param("id") UUID id);

    @Modifying(flushAutomatically = true)
    @Query("update Coupon c set c.usedCount = case when c.usedCount > 0 then c.usedCount - 1 else 0 end, c.version = c.version + 1 where c.id = :id")
    int decrementUsage(@Param("id") UUID id);
}
