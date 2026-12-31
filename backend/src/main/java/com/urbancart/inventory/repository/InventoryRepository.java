package com.urbancart.inventory.repository;

import com.urbancart.inventory.entity.Inventory;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InventoryRepository extends JpaRepository<Inventory, UUID> {
    Optional<Inventory> findByVariantId(UUID variantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from Inventory i where i.variant.id = :variantId")
    Optional<Inventory> findByVariantIdForUpdate(@Param("variantId") UUID variantId);

    @Query("select count(i) from Inventory i where i.quantity - i.reservedQuantity <= :threshold")
    long countLowStock(@Param("threshold") int threshold);

    List<Inventory> findByVariantIdIn(Collection<UUID> variantIds);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Inventory i
               set i.reservedQuantity = i.reservedQuantity + :qty,
                   i.version = i.version + 1,
                   i.updatedAt = CURRENT_TIMESTAMP
             where i.variant.id = :variantId
               and i.quantity - i.reservedQuantity >= :qty
            """)
    int reserve(@Param("variantId") UUID variantId, @Param("qty") int quantity);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Inventory i
               set i.reservedQuantity = i.reservedQuantity - :qty,
                   i.version = i.version + 1,
                   i.updatedAt = CURRENT_TIMESTAMP
             where i.variant.id = :variantId
               and i.reservedQuantity >= :qty
            """)
    int releaseReserved(@Param("variantId") UUID variantId, @Param("qty") int quantity);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Inventory i
               set i.quantity = i.quantity - :qty,
                   i.reservedQuantity = i.reservedQuantity - :qty,
                   i.version = i.version + 1,
                   i.updatedAt = CURRENT_TIMESTAMP
             where i.variant.id = :variantId
               and i.reservedQuantity >= :qty
               and i.quantity >= :qty
            """)
    int confirmReserved(@Param("variantId") UUID variantId, @Param("qty") int quantity);

    @Modifying(flushAutomatically = true)
    @Query("""
            update Inventory i
               set i.quantity = i.quantity + :qty,
                   i.version = i.version + 1,
                   i.updatedAt = CURRENT_TIMESTAMP
             where i.variant.id = :variantId
            """)
    int restock(@Param("variantId") UUID variantId, @Param("qty") int quantity);

    @Modifying
    @Query("update Inventory i set i.reservedQuantity = 0 where i.reservedQuantity > 0")
    int releaseAllReservationsForStartupRecovery();
}
