package com.urbancart.auth.service;

import com.urbancart.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory sliding-window limiter for login attempts. A production cluster
 * should back this with Redis or a gateway-level limiter; the interface is
 * intentionally small so it can be replaced without touching AuthService.
 */
@Component
@RequiredArgsConstructor
public class LoginAttemptService {
    private final AppProperties properties;
    private final Map<String, Deque<Instant>> attempts = new ConcurrentHashMap<>();

    public void checkAllowed(String key) {
        Deque<Instant> window = attempts.get(key);
        if (window == null) return;
        synchronized (window) {
            prune(window);
            if (window.size() >= properties.getSecurity().getLoginMaxAttempts()) {
                throw new com.urbancart.common.exception.RateLimitException(
                        "Too many sign-in attempts. Please wait a few minutes and try again.");
            }
        }
    }

    public void recordFailure(String key) {
        Deque<Instant> window = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (window) {
            prune(window);
            window.addLast(Instant.now());
        }
    }

    public void reset(String key) {
        attempts.remove(key);
    }

    private void prune(Deque<Instant> window) {
        Instant cutoff = Instant.now().minus(properties.getSecurity().getLoginWindow());
        while (!window.isEmpty() && !window.peekFirst().isAfter(cutoff)) {
            window.pollFirst();
        }
    }
}
