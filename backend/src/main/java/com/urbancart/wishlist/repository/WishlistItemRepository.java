package com.urbancart.wishlist.repository;

import com.urbancart.wishlist.entity.WishlistItem;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WishlistItemRepository extends JpaRepository<WishlistItem, UUID> {
    @EntityGraph(attributePaths = {"product", "product.category", "product.brand"})
    List<WishlistItem> findByWishlistIdOrderByCreatedAtDesc(UUID wishlistId);

    boolean existsByWishlistIdAndProductId(UUID wishlistId, UUID productId);

    Optional<WishlistItem> findByWishlistIdAndProductId(UUID wishlistId, UUID productId);

    @Modifying
    @Query("delete from WishlistItem i where i.wishlist.id = :wishlistId and i.product.id = :productId")
    int deleteByWishlistIdAndProductId(@Param("wishlistId") UUID wishlistId, @Param("productId") UUID productId);
}
