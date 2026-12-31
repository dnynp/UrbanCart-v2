package com.urbancart.auth.service;

import com.urbancart.auth.dto.AuthDtos.*;
import com.urbancart.auth.entity.PasswordResetToken;
import com.urbancart.auth.entity.RefreshToken;
import com.urbancart.auth.repository.PasswordResetTokenRepository;
import com.urbancart.auth.repository.RefreshTokenRepository;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.UnauthorizedException;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.common.util.Hashing;
import com.urbancart.common.util.Money;
import com.urbancart.config.AppProperties;
import com.urbancart.security.JwtService;
import com.urbancart.user.entity.Role;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.RoleRepository;
import com.urbancart.user.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttemptService;
    private final AppProperties properties;

    /** Lazily encoded once so unknown-email logins still pay for a real bcrypt comparison. */
    private String dummyPasswordHash;

    @jakarta.annotation.PostConstruct
    void prepareDummyHash() {
        this.dummyPasswordHash = passwordEncoder.encode("invalid-placeholder-password");
    }

    @Transactional
    public AuthResponse register(RegisterRequest request, String userAgent, String ip) {
        String email = request.email().trim().toLowerCase();
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new ConflictException("EMAIL_TAKEN", "An account with this email already exists.");
        }
        Role customerRole = roleRepository.findByName(Role.CUSTOMER)
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role is missing"));
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setPhone(request.phone() == null || request.phone().isBlank() ? null : request.phone().trim());
        user.setRole(customerRole);
        user.setStatus(User.Status.ACTIVE);
        user = userRepository.save(user);
        outboxEventRepository.save(new OutboxEvent("USER", user.getId(), "USER_REGISTERED",
                Map.of("userId", user.getId().toString(), "email", email)));
        return issueForNewSession(user, userAgent, ip);
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse login(LoginRequest request, String ip, String userAgent) {
        String email = request.email().trim().toLowerCase();
        String key = email + "|" + ip;
        loginAttemptService.checkAllowed(key);

        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        // Always run a bcrypt comparison to keep timing uniform for unknown emails.
        boolean matches = user != null
                ? passwordEncoder.matches(request.password(), user.getPasswordHash())
                : passwordEncoder.matches(request.password(), dummyPasswordHash);
        if (user == null || !matches) {
            loginAttemptService.recordFailure(key);
            if (user != null) {
                user.setFailedLoginCount(user.getFailedLoginCount() + 1);
                if (user.getFailedLoginCount() >= properties.getSecurity().getLoginMaxAttempts()) {
                    user.setLockedUntil(Instant.now().plus(properties.getSecurity().getLoginWindow()));
                }
                userRepository.save(user);
            }
            throw new UnauthorizedException("INVALID_CREDENTIALS", "Email or password is incorrect.");
        }

        Instant now = Instant.now();
        if (user.getStatus() == User.Status.DISABLED) {
            throw new UnauthorizedException("ACCOUNT_DISABLED", "This account has been disabled. Contact support.");
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            throw new UnauthorizedException("ACCOUNT_LOCKED", "This account is temporarily locked. Try again later.");
        }
        if (user.getStatus() == User.Status.LOCKED) {
            // Temporary lockouts auto-expire (locked_until in the past); an indefinite admin lock has no expiry.
            if (user.getLockedUntil() == null) {
                throw new UnauthorizedException("ACCOUNT_LOCKED", "This account has been locked. Contact support.");
            }
            user.setStatus(User.Status.ACTIVE);
        }
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        if (user.getStatus() == User.Status.LOCKED) {
            user.setStatus(User.Status.ACTIVE);
        }
        userRepository.save(user);
        loginAttemptService.reset(key);
        return issueForNewSession(user, userAgent, ip);
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public AuthResponse refresh(String rawToken, String ip, String userAgent) {
        String hash = Hashing.sha256Hex(rawToken);
        RefreshToken stored = refreshTokenRepository.findByTokenHashForUpdate(hash)
                .orElseThrow(() -> new UnauthorizedException("REFRESH_INVALID", "Session expired. Please sign in again."));
        Instant now = Instant.now();
        if (stored.getRevokedAt() != null) {
            // Reuse of a rotated token signals theft: revoke the whole token family.
            refreshTokenRepository.revokeFamily(stored.getFamilyId(), now);
            throw new UnauthorizedException("REFRESH_REUSED", "Session expired. Please sign in again.");
        }
        if (stored.getExpiresAt().isBefore(now)) {
            stored.setRevokedAt(now);
            refreshTokenRepository.save(stored);
            throw new UnauthorizedException("REFRESH_EXPIRED", "Session expired. Please sign in again.");
        }
        User user = userRepository.findById(stored.getUserId())
                .orElseThrow(() -> new UnauthorizedException("REFRESH_INVALID", "Session expired. Please sign in again."));
        if (user.getStatus() != User.Status.ACTIVE) {
            refreshTokenRepository.revokeFamily(stored.getFamilyId(), now);
            throw new UnauthorizedException("ACCOUNT_DISABLED", "This account is not active.");
        }
        RefreshToken rotated = persistRefreshToken(user, stored.getFamilyId(), ip, userAgent);
        stored.setRevokedAt(now);
        stored.setReplacedBy(rotated.getId());
        refreshTokenRepository.save(stored);
        return buildAuth(user, rotated);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) return;
        refreshTokenRepository.findByTokenHash(Hashing.sha256Hex(rawRefreshToken)).ifPresent(token ->
                refreshTokenRepository.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    @Transactional
    public MessageResponse forgotPassword(ForgotPasswordRequest request) {
        String email = request.email().trim().toLowerCase();
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        String resetToken = null;
        if (user != null && user.getStatus() == User.Status.ACTIVE) {
            Instant now = Instant.now();
            passwordResetTokenRepository.invalidateAllForUser(user.getId(), now);
            PasswordResetToken token = new PasswordResetToken();
            token.setUserId(user.getId());
            String raw = Hashing.randomToken(32);
            token.setTokenHash(Hashing.sha256Hex(raw));
            token.setExpiresAt(now.plus(properties.getPasswordReset().getTtl()));
            passwordResetTokenRepository.save(token);
            outboxEventRepository.save(new OutboxEvent("USER", user.getId(), "PASSWORD_RESET_REQUESTED",
                    Map.of("email", email, "tokenHash", token.getTokenHash())));
            if (properties.getPasswordReset().isExposeToken()) {
                resetToken = raw;
            }
        }
        return new MessageResponse(
                "If an account exists for that email, a password reset link has been sent.", resetToken);
    }

    @Transactional(noRollbackFor = UnauthorizedException.class)
    public MessageResponse resetPassword(ResetPasswordRequest request) {
        PasswordResetToken token = passwordResetTokenRepository.findByTokenHash(Hashing.sha256Hex(request.token()))
                .orElseThrow(() -> new UnauthorizedException("RESET_INVALID", "This reset link is invalid or has expired."));
        Instant now = Instant.now();
        if (token.getUsedAt() != null || token.getExpiresAt().isBefore(now)) {
            throw new UnauthorizedException("RESET_INVALID", "This reset link is invalid or has expired.");
        }
        User user = userRepository.findById(token.getUserId())
                .orElseThrow(() -> new UnauthorizedException("RESET_INVALID", "This reset link is invalid or has expired."));
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        if (user.getStatus() == User.Status.LOCKED && user.getLockedUntil() != null) {
            // A password reset clears a temporary lockout, never an indefinite administrative lock.
            user.setStatus(User.Status.ACTIVE);
        }
        user.setFailedLoginCount(0);
        user.setLockedUntil(null);
        userRepository.save(user);
        token.setUsedAt(now);
        passwordResetTokenRepository.save(token);
        passwordResetTokenRepository.invalidateAllForUser(user.getId(), now);
        refreshTokenRepository.revokeAllForUser(user.getId(), now);
        return new MessageResponse("Your password has been reset. You can now sign in.");
    }

    private AuthResponse issueForNewSession(User user, String userAgent, String ip) {
        RefreshToken refresh = persistRefreshToken(user, UUID.randomUUID(), ip, userAgent);
        return buildAuth(user, refresh);
    }

    private RefreshToken persistRefreshToken(User user, UUID familyId, String ip, String userAgent) {
        String raw = Hashing.randomToken(48);
        RefreshToken token = new RefreshToken();
        token.setUserId(user.getId());
        token.setTokenHash(Hashing.sha256Hex(raw));
        token.setFamilyId(familyId);
        token.setExpiresAt(Instant.now().plus(properties.getJwt().getRefreshTokenTtl()));
        token.setUserAgent(userAgent == null ? null : userAgent.substring(0, Math.min(255, userAgent.length())));
        token.setIpAddress(ip);
        RefreshToken saved = refreshTokenRepository.save(token);
        // The raw value is returned once through a transient field on the entity.
        saved.setRawValue(raw);
        return saved;
    }

    private AuthResponse buildAuth(User user, RefreshToken refreshToken) {
        String access = jwtService.generateAccessToken(user.getId(), user.getEmail(), user.getRole().getName());
        return new AuthResponse(access, refreshToken.rawValue(), "Bearer",
                jwtService.accessTokenTtlSeconds(), UserResponse.from(user));
    }

    /** Extracts the user id from a possibly expired access token, for logout auditing. */
    public UUID userIdFromAccessToken(String token) {
        try {
            return UUID.fromString(jwtService.parseAccessToken(token).getSubject());
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }
}
