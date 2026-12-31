package com.urbancart.review.repository;

import com.urbancart.review.entity.Review;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<Review, UUID>, JpaSpecificationExecutor<Review> {
    @Query(value = "select r from Review r join fetch r.user where r.product.id = :productId and r.status = :status",
            countQuery = "select count(r) from Review r where r.product.id = :productId and r.status = :status")
    Page<Review> findForProduct(@Param("productId") UUID productId, @Param("status") Review.Status status, Pageable pageable);

    Optional<Review> findByProductIdAndUserId(UUID productId, UUID userId);

    Optional<Review> findByIdAndUserId(UUID id, UUID userId);

    @Query("select coalesce(avg(r.rating), 0) from Review r where r.product.id = :productId and r.status = 'APPROVED'")
    double averageApprovedRating(@Param("productId") UUID productId);

    long countByProductIdAndStatus(UUID productId, Review.Status status);

    long countByStatus(Review.Status status);
}
