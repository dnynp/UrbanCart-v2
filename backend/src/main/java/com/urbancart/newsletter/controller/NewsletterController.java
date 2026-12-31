package com.urbancart.newsletter.controller;

import com.urbancart.common.exception.RateLimitException;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.newsletter.entity.NewsletterSubscriber;
import com.urbancart.newsletter.repository.NewsletterSubscriberRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
@RequestMapping("/api/v1/newsletter")
@RequiredArgsConstructor
public class NewsletterController {
    private final NewsletterSubscriberRepository repository;
    private final ConcurrentHashMap<String, AtomicInteger> attempts = new ConcurrentHashMap<>();

    @PostMapping
    public ApiResponse<SubscriptionResponse> subscribe(@Valid @RequestBody NewsletterRequest request) {
        String email = request.email().trim().toLowerCase();
        // Public unauthenticated write: modest in-memory flood guard per email.
        AtomicInteger counter = attempts.computeIfAbsent(email, key -> new AtomicInteger());
        if (counter.incrementAndGet() > 20) {
            throw new RateLimitException("Too many requests. Please try again later.");
        }
        if (!repository.existsByEmailIgnoreCase(email)) {
            repository.save(new NewsletterSubscriber(email));
        }
        return ApiResponse.ok(new SubscriptionResponse(email));
    }

    public record NewsletterRequest(@NotBlank @Email @Size(max = 320) String email) {
    }

    public record SubscriptionResponse(String email) {
    }
}
