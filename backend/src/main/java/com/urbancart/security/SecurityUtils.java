package com.urbancart.security;

import com.urbancart.common.exception.UnauthorizedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;
import java.util.UUID;

public final class SecurityUtils {
    private SecurityUtils() {
    }

    public static Optional<UUID> currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SecurityUser user) {
            return Optional.of(user.getId());
        }
        return Optional.empty();
    }

    public static UUID requireUserId() {
        return currentUserId().orElseThrow(() -> new UnauthorizedException("UNAUTHORIZED", "Sign in to continue."));
    }

    public static SecurityUser requireUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SecurityUser user) {
            return user;
        }
        throw new UnauthorizedException("UNAUTHORIZED", "Sign in to continue.");
    }

    public static boolean isAdmin() {
        return currentUserId().isPresent() && requireUser().getRole().equals("ADMIN");
    }
}
