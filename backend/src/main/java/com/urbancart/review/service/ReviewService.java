package com.urbancart.review.service;

import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.product.entity.Product;
import com.urbancart.product.repository.ProductRepository;
import com.urbancart.review.dto.ReviewDtos.ReviewRequest;
import com.urbancart.review.dto.ReviewDtos.ReviewResponse;
import com.urbancart.review.entity.Review;
import com.urbancart.review.repository.ReviewRepository;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReviewService {
    private static final Set<CustomerOrder.Status> PURCHASED_STATUSES = EnumSet.of(
            CustomerOrder.Status.PAID, CustomerOrder.Status.PROCESSING, CustomerOrder.Status.SHIPPED,
            CustomerOrder.Status.DELIVERED, CustomerOrder.Status.RETURN_REQUESTED);

    private final ReviewRepository reviewRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final OrderRepository orderRepository;

    @Transactional(readOnly = true)
    public Page<ReviewResponse> listApproved(UUID productId, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size)),
                Sort.by(Sort.Order.desc("createdAt")));
        return reviewRepository.findForProduct(productId, Review.Status.APPROVED, pageable).map(ReviewResponse::from);
    }

    /**
     * Creates a review. Reviews tied to a paid order are verified purchases and
     * are published immediately; all other reviews enter moderation.
     */
    @Transactional
    public ReviewResponse create(UUID userId, UUID productId, ReviewRequest request) {
        Product product = productRepository.findByIdAndActiveTrue(productId)
                .orElseThrow(() -> new NotFoundException("Product not found."));
        if (reviewRepository.findByProductIdAndUserId(productId, userId).isPresent()) {
            throw new ConflictException("REVIEW_EXISTS", "You have already reviewed this product.");
        }
        User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
        boolean verified = orderRepository.countPurchasedByUser(userId, productId, PURCHASED_STATUSES) > 0;
        Review review = new Review();
        review.setProduct(product);
        review.setUser(user);
        review.setRating(request.rating());
        review.setTitle(request.title().trim());
        review.setBody(request.body().trim());
        review.setVerifiedPurchase(verified);
        review.setStatus(verified ? Review.Status.APPROVED : Review.Status.PENDING);
        review = reviewRepository.save(review);
        if (review.getStatus() == Review.Status.APPROVED) recalculate(productId);
        return ReviewResponse.from(review);
    }

    @Transactional
    public ReviewResponse update(UUID userId, UUID reviewId, ReviewRequest request) {
        Review review = reviewRepository.findByIdAndUserId(reviewId, userId)
                .orElseThrow(() -> new NotFoundException("Review not found."));
        review.setRating(request.rating());
        review.setTitle(request.title().trim());
        review.setBody(request.body().trim());
        // Edited content is re-moderated unless it is a verified purchase.
        review.setStatus(review.isVerifiedPurchase() ? Review.Status.APPROVED : Review.Status.PENDING);
        review = reviewRepository.save(review);
        recalculate(review.getProduct().getId());
        return ReviewResponse.from(review);
    }

    @Transactional
    public void deleteOwn(UUID userId, UUID reviewId) {
        Review review = reviewRepository.findByIdAndUserId(reviewId, userId)
                .orElseThrow(() -> new NotFoundException("Review not found."));
        UUID productId = review.getProduct().getId();
        reviewRepository.delete(review);
        reviewRepository.flush();
        recalculate(productId);
    }

    @Transactional
    public ReviewResponse moderate(UUID reviewId, String status) {
        Review review = reviewRepository.findById(reviewId).orElseThrow(() -> new NotFoundException("Review not found."));
        Review.Status target;
        try {
            target = Review.Status.valueOf(status.trim().toUpperCase());
        } catch (RuntimeException ex) {
            throw new com.urbancart.common.exception.BadRequestException("INVALID_REVIEW_STATUS", "Status must be APPROVED or REJECTED.");
        }
        if (target == Review.Status.PENDING) {
            throw new com.urbancart.common.exception.BadRequestException("INVALID_REVIEW_STATUS", "Status must be APPROVED or REJECTED.");
        }
        review.setStatus(target);
        review = reviewRepository.save(review);
        recalculate(review.getProduct().getId());
        return ReviewResponse.from(review);
    }

    @Transactional(readOnly = true)
    public Page<ReviewResponse> adminList(String status, int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.min(50, Math.max(1, size)),
                Sort.by(Sort.Order.desc("createdAt")));
        Specification<Review> spec = (root, cq, cb) -> {
            if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
                try {
                    return cb.equal(root.get("status"), Review.Status.valueOf(status.trim().toUpperCase()));
                } catch (IllegalArgumentException ignored) {
                    return cb.disjunction();
                }
            }
            return cb.conjunction();
        };
        return reviewRepository.findAll(spec, pageable).map(ReviewResponse::from);
    }

    /**
     * Recomputes the catalogue rating as a weighted blend of the seeded review
     * history and approved user reviews, so ratings stay stable and honest.
     */
    private void recalculate(UUID productId) {
        Product product = productRepository.findById(productId).orElse(null);
        if (product == null) return;
        java.util.List<Review> approved = reviewRepository.findAll((root, cq, cb) -> cb.and(
                cb.equal(root.get("product").get("id"), productId),
                cb.equal(root.get("status"), Review.Status.APPROVED),
                cb.isFalse(root.get("seeded"))));
        long seededCount = product.getSeededReviewCount();
        double seededTotal = product.getSeededRating().doubleValue() * seededCount;
        double userTotal = approved.stream().mapToInt(Review::getRating).sum();
        long totalCount = seededCount + approved.size();
        double average = totalCount == 0 ? 0 : (seededTotal + userTotal) / totalCount;
        product.setRating(BigDecimal.valueOf(average).setScale(2, RoundingMode.HALF_UP));
        product.setReviewCount(Math.toIntExact(Math.min(Integer.MAX_VALUE, totalCount)));
        productRepository.save(product);
    }
}
