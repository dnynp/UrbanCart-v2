package com.urbancart.review.dto;

import com.urbancart.review.entity.Review;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.UUID;

public final class ReviewDtos {
    private ReviewDtos() {
    }

    public record ReviewRequest(
            @NotNull @Min(1) @Max(5) Integer rating,
            @NotBlank @Size(max = 140) String title,
            @NotBlank @Size(min = 10, max = 4000) String body
    ) {
    }

    public record ReviewResponse(
            UUID id, UUID productId, UUID userId, String authorName, int rating, String title, String body,
            boolean verifiedPurchase, String status, Instant createdAt, Instant updatedAt
    ) {
        public static ReviewResponse from(Review review) {
            String first = review.getUser().getFirstName() == null ? "" : review.getUser().getFirstName().trim();
            String last = review.getUser().getLastName() == null ? "" : review.getUser().getLastName().trim();
            String author = (first + " " + (last.isEmpty() ? "" : last.substring(0, 1) + ".")).trim();
            return new ReviewResponse(review.getId(), review.getProduct().getId(), review.getUser().getId(),
                    author.isEmpty() ? "UrbanCart customer" : author, review.getRating(), review.getTitle(),
                    review.getBody(), review.isVerifiedPurchase(), review.getStatus().name(),
                    review.getCreatedAt(), review.getUpdatedAt());
        }
    }

    public record RatingSummary(double average, long count, int distribution5, int distribution4,
                                int distribution3, int distribution2, int distribution1) {
    }
}
