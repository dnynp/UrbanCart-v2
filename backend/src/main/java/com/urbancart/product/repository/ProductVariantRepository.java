package com.urbancart.product.repository;

import com.urbancart.product.entity.ProductVariant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductVariantRepository extends JpaRepository<ProductVariant, UUID> {
    List<ProductVariant> findByProductIdOrderByCreatedAtAsc(UUID productId);

    Optional<ProductVariant> findByIdAndActiveTrue(UUID id);

    Optional<ProductVariant> findBySkuIgnoreCase(String sku);

    @Modifying
    @Query("delete from ProductVariant v where v.product.id = :productId and v.id not in :keepIds")
    int deleteByProductIdAndIdNotIn(@Param("productId") UUID productId, @Param("keepIds") List<UUID> keepIds);
}
