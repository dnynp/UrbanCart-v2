package com.urbancart.admin.service;

import com.urbancart.admin.dto.AdminDtos.CustomerResponse;
import com.urbancart.admin.dto.AdminDtos.CustomerStatusRequest;
import com.urbancart.auth.repository.RefreshTokenRepository;
import com.urbancart.checkout.dto.CheckoutDtos.OrderResponse;
import com.urbancart.checkout.dto.CheckoutDtos.OrderSummaryResponse;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.order.entity.CustomerOrder;
import com.urbancart.order.repository.OrderRepository;
import com.urbancart.order.service.OrderService;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdminUserService {
    private static final Set<CustomerOrder.Status> SPEND_STATUSES = EnumSet.of(
            CustomerOrder.Status.PAID, CustomerOrder.Status.PROCESSING, CustomerOrder.Status.SHIPPED,
            CustomerOrder.Status.DELIVERED, CustomerOrder.Status.RETURN_REQUESTED);

    private final UserRepository userRepository;
    private final OrderRepository orderRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    @Transactional(readOnly = true)
    public Page<CustomerResponse> list(String search, String role, String status, int page, int size) {
        Specification<User> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (search != null && !search.isBlank()) {
                String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("email")), pattern),
                        cb.like(cb.lower(root.get("firstName")), pattern),
                        cb.like(cb.lower(root.get("lastName")), pattern)));
            }
            if (role != null && !role.isBlank()) {
                predicates.add(cb.equal(cb.upper(root.get("role").get("name")), role.trim().toUpperCase(Locale.ROOT)));
            }
            if (status != null && !status.isBlank()) {
                try {
                    predicates.add(cb.equal(root.get("status"), User.Status.valueOf(status.trim().toUpperCase(Locale.ROOT))));
                } catch (IllegalArgumentException ex) {
                    throw new BadRequestException("INVALID_STATUS", "Unknown customer status filter.");
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<User> users = userRepository.findAll(spec,
                PageRequest.of(Math.max(0, page), Math.min(100, Math.max(1, size)), Sort.by(Sort.Order.desc("createdAt"))));
        return users.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(UUID id) {
        return toResponse(require(id));
    }

    @Transactional
    public CustomerResponse updateStatus(UUID actorId, UUID targetId, CustomerStatusRequest request) {
        User user = require(targetId);
        User.Status target;
        try {
            target = User.Status.valueOf(request.status().trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_STATUS", "Status must be ACTIVE, DISABLED or LOCKED.");
        }
        if (user.getId().equals(actorId) && target != User.Status.ACTIVE) {
            throw new BadRequestException("SELF_LOCKOUT", "You cannot disable or lock your own admin account.");
        }
        if (user.getRole().getName().equals("ADMIN") && target != User.Status.ACTIVE) {
            throw new BadRequestException("ADMIN_PROTECTED", "Administrator accounts cannot be disabled from this endpoint.");
        }
        user.setStatus(target);
        if (target == User.Status.ACTIVE) {
            user.setFailedLoginCount(0);
            user.setLockedUntil(null);
        } else if (target == User.Status.LOCKED) {
            user.setLockedUntil(null); // Indefinite lock until an admin reactivates the account.
            refreshTokenRepository.revokeAllForUser(user.getId(), Instant.now());
        } else {
            refreshTokenRepository.revokeAllForUser(user.getId(), Instant.now());
        }
        return toResponse(userRepository.save(user));
    }

    private CustomerResponse toResponse(User user) {
        BigDecimal spent = orderRepository.sumSpendByUser(user.getId(), SPEND_STATUSES);
        return new CustomerResponse(user.getId(), user.getEmail(), user.getFirstName(), user.getLastName(),
                user.fullName(), user.getPhone(), user.getRole().getName(), user.getStatus().name(),
                user.isEmailVerified(), user.getFailedLoginCount(), user.getLockedUntil(), user.getLastLoginAt(),
                user.getCreatedAt(), orderRepository.countByUserId(user.getId()),
                spent == null ? BigDecimal.ZERO : spent);
    }

    private User require(UUID id) {
        return userRepository.findById(id).orElseThrow(() -> new NotFoundException("Customer not found."));
    }
}
