package com.urbancart.auth.service;

import com.urbancart.auth.dto.AuthDtos.*;
import com.urbancart.auth.entity.PasswordResetToken;
import com.urbancart.auth.entity.RefreshToken;
import com.urbancart.auth.repository.PasswordResetTokenRepository;
import com.urbancart.auth.repository.RefreshTokenRepository;
import com.urbancart.common.exception.ApiException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.RateLimitException;
import com.urbancart.common.exception.UnauthorizedException;
import com.urbancart.common.persistence.OutboxEvent;
import com.urbancart.common.persistence.OutboxEventRepository;
import com.urbancart.common.util.Hashing;
import com.urbancart.config.AppProperties;
import com.urbancart.security.JwtService;
import com.urbancart.user.entity.Role;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.RoleRepository;
import com.urbancart.user.repository.UserRepository;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private JwtService jwtService;

    private AppProperties properties;
    private LoginAttemptService loginAttemptService;
    private AuthService authService;
    private User user;
    private Role customerRole;
    private UUID userId;

    @BeforeEach
    void setUp() {
        properties = new AppProperties();
        properties.getSecurity().setLoginMaxAttempts(5);
        properties.getSecurity().setLoginWindow(Duration.ofMinutes(15));
        properties.getPasswordReset().setTtl(Duration.ofMinutes(30));
        properties.getPasswordReset().setExposeToken(false);
        loginAttemptService = new LoginAttemptService(properties);
        authService = new AuthService(userRepository, roleRepository, refreshTokenRepository,
                passwordResetTokenRepository, outboxEventRepository, passwordEncoder, jwtService,
                loginAttemptService, properties);

        lenient().when(passwordEncoder.encode(anyString()))
                .thenAnswer(inv -> "encoded:" + inv.getArgument(0));
        lenient().when(passwordEncoder.matches(anyString(), anyString()))
                .thenAnswer(inv -> {
                    String raw = inv.getArgument(0);
                    String hash = inv.getArgument(1);
                    return hash != null && hash.equals("encoded:" + raw);
                });
        lenient().when(jwtService.generateAccessToken(any(), anyString(), anyString()))
                .thenReturn("access-token");
        lenient().when(jwtService.accessTokenTtlSeconds()).thenReturn(900L);
        lenient().when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        lenient().when(refreshTokenRepository.save(any(RefreshToken.class))).thenAnswer(inv -> {
            RefreshToken saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        lenient().when(passwordResetTokenRepository.save(any(PasswordResetToken.class))).thenAnswer(inv -> {
            PasswordResetToken saved = inv.getArgument(0);
            if (saved.getId() == null) saved.setId(UUID.randomUUID());
            return saved;
        });
        lenient().when(outboxEventRepository.save(any(OutboxEvent.class))).thenAnswer(inv -> inv.getArgument(0));

        customerRole = new Role(Role.CUSTOMER);
        customerRole.setId((short) 1);
        userId = UUID.randomUUID();
        user = new User();
        user.setId(userId);
        user.setEmail("ada@example.com");
        user.setPasswordHash("encoded:correct-password");
        user.setFirstName("Ada");
        user.setLastName("Lovelace");
        user.setRole(customerRole);
        user.setStatus(User.Status.ACTIVE);
        user.setFailedLoginCount(0);

        authService.prepareDummyHash();
    }

    // ---------- register ----------

    @Test
    void registerCreatesCustomerAndIssuesSession() {
        RegisterRequest request = new RegisterRequest(" Ada ", " Lovelace ", "  Ada@Example.COM ",
                "correct-password", " 555-0100 ");
        when(userRepository.existsByEmailIgnoreCase("ada@example.com")).thenReturn(false);
        when(roleRepository.findByName(Role.CUSTOMER)).thenReturn(Optional.of(customerRole));

        AuthResponse response = authService.register(request, "Mozilla/5.0", "1.2.3.4");

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.expiresIn()).isEqualTo(900);
        assertThat(response.user().email()).isEqualTo("ada@example.com");
        assertThat(response.user().role()).isEqualTo(Role.CUSTOMER);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User saved = userCaptor.getValue();
        assertThat(saved.getEmail()).isEqualTo("ada@example.com");
        assertThat(saved.getPasswordHash()).isEqualTo("encoded:correct-password");
        assertThat(saved.getFirstName()).isEqualTo("Ada");
        assertThat(saved.getLastName()).isEqualTo("Lovelace");
        assertThat(saved.getPhone()).isEqualTo("555-0100");
        assertThat(saved.getStatus()).isEqualTo(User.Status.ACTIVE);
        assertThat(saved.getRole()).isSameAs(customerRole);

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo("USER_REGISTERED");
        assertThat(outboxCaptor.getValue().getAggregateId()).isEqualTo(saved.getId());

        ArgumentCaptor<RefreshToken> tokenCaptor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(tokenCaptor.capture());
        RefreshToken refresh = tokenCaptor.getValue();
        assertThat(refresh.getUserId()).isEqualTo(saved.getId());
        assertThat(refresh.getTokenHash()).isEqualTo(Hashing.sha256Hex(response.refreshToken()));
        assertThat(refresh.getExpiresAt()).isAfter(Instant.now().plus(Duration.ofDays(6)));
        assertThat(refresh.getFamilyId()).isNotNull();
    }

    @Test
    void registerRejectsDuplicateEmailCaseInsensitively() {
        RegisterRequest request = new RegisterRequest("Ada", "Lovelace", "ADA@example.com",
                "correct-password", null);
        when(userRepository.existsByEmailIgnoreCase("ada@example.com")).thenReturn(true);

        Throwable thrown = catchThrowable(() -> authService.register(request, null, "1.1.1.1"));

        assertThat(thrown).isInstanceOf(ConflictException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("EMAIL_TAKEN");
        verify(userRepository, never()).save(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    void registerFailsWhenCustomerRoleMissing() {
        RegisterRequest request = new RegisterRequest("Ada", "Lovelace", "ada@example.com",
                "correct-password", null);
        when(userRepository.existsByEmailIgnoreCase("ada@example.com")).thenReturn(false);
        when(roleRepository.findByName(Role.CUSTOMER)).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.register(request, null, "1.1.1.1"));

        assertThat(thrown).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CUSTOMER role is missing");
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerStoresNullPhoneForBlankValue() {
        RegisterRequest request = new RegisterRequest("Ada", "Lovelace", "new@example.com",
                "correct-password", "   ");
        when(userRepository.existsByEmailIgnoreCase("new@example.com")).thenReturn(false);
        when(roleRepository.findByName(Role.CUSTOMER)).thenReturn(Optional.of(customerRole));

        authService.register(request, null, "1.1.1.1");

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertThat(captor.getValue().getPhone()).isNull();
    }

    // ---------- login ----------

    @Test
    void loginSucceedsAndClearsFailureState() {
        user.setFailedLoginCount(3);
        user.setLockedUntil(Instant.now().minusSeconds(60));
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        // Pre-existing attempt history for the same key must be cleared on success.
        String key = "ada@example.com|1.2.3.4";
        loginAttemptService.recordFailure(key);
        loginAttemptService.recordFailure(key);

        AuthResponse response = authService.login(
                new LoginRequest("  Ada@Example.com ", "correct-password"), "1.2.3.4", "UA");

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(user.getFailedLoginCount()).isZero();
        assertThat(user.getLockedUntil()).isNull();
        assertThat(user.getLastLoginAt()).isNotNull();
        assertThat(user.getStatus()).isEqualTo(User.Status.ACTIVE);
        verify(userRepository).save(user);
        verify(refreshTokenRepository).save(any(RefreshToken.class));
        // Reset means a fresh attempt history does not immediately rate limit.
        loginAttemptService.recordFailure(key);
        loginAttemptService.recordFailure(key);
        loginAttemptService.recordFailure(key);
        loginAttemptService.recordFailure(key);
        loginAttemptService.checkAllowed(key);
    }

    @Test
    void wrongPasswordIncrementsFailureCountWithoutLockoutBelowThreshold() {
        user.setFailedLoginCount(1);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "wrong-password"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(user.getFailedLoginCount()).isEqualTo(2);
        assertThat(user.getLockedUntil()).isNull();
        verify(userRepository).save(user);
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void fifthFailedLoginLocksAccountTemporarily() {
        user.setFailedLoginCount(4);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));
        Instant before = Instant.now();

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "wrong-password"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(user.getFailedLoginCount()).isEqualTo(5);
        assertThat(user.getLockedUntil()).isNotNull();
        assertThat(user.getLockedUntil()).isAfterOrEqualTo(before.plus(Duration.ofMinutes(15)));
        assertThat(user.getStatus()).isEqualTo(User.Status.ACTIVE);
    }

    @Test
    void loginUnknownEmailPerformsDummyHashComparisonAndDoesNotSaveUser() {
        when(userRepository.findByEmailIgnoreCase("ghost@example.com")).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ghost@example.com", "whatever"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("INVALID_CREDENTIALS");
        verify(passwordEncoder).matches(eq("whatever"), eq("encoded:invalid-placeholder-password"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginRejectsDisabledAccountEvenWithCorrectPassword() {
        user.setStatus(User.Status.DISABLED);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ACCOUNT_DISABLED");
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void loginRejectsAccountWithFutureTemporaryLock() {
        user.setLockedUntil(Instant.now().plus(Duration.ofMinutes(5)));
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void loginRejectsIndefiniteAdministrativeLock() {
        user.setStatus(User.Status.LOCKED);
        user.setLockedUntil(null);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "1.2.3.4", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ACCOUNT_LOCKED");
    }

    @Test
    void loginReactivatesAccountWhoseTemporaryLockExpired() {
        user.setStatus(User.Status.LOCKED);
        user.setLockedUntil(Instant.now().minusSeconds(30));
        user.setFailedLoginCount(5);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        AuthResponse response = authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "1.2.3.4", "UA");

        assertThat(response).isNotNull();
        assertThat(user.getStatus()).isEqualTo(User.Status.ACTIVE);
        assertThat(user.getLockedUntil()).isNull();
        assertThat(user.getFailedLoginCount()).isZero();
    }

    @Test
    void loginIsRateLimitedAfterTooManyFailuresForSameEmailAndIp() {
        String key = "ada@example.com|9.9.9.9";
        for (int i = 0; i < 5; i++) loginAttemptService.recordFailure(key);

        Throwable thrown = catchThrowable(() -> authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "9.9.9.9", "UA"));

        assertThat(thrown).isInstanceOf(RateLimitException.class);
        verify(userRepository, never()).findByEmailIgnoreCase(anyString());
    }

    @Test
    void failuresFromDifferentIpDoNotBlockLogin() {
        String key = "ada@example.com|9.9.9.9";
        for (int i = 0; i < 5; i++) loginAttemptService.recordFailure(key);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        AuthResponse response = authService.login(
                new LoginRequest("ada@example.com", "correct-password"), "8.8.8.8", "UA");

        assertThat(response).isNotNull();
    }

    // ---------- refresh ----------

    @Test
    void refreshRotatesTokenAndRevokesOldOne() {
        String raw = "raw-refresh-token";
        RefreshToken stored = storedRefreshToken(raw);
        when(refreshTokenRepository.findByTokenHashForUpdate(Hashing.sha256Hex(raw)))
                .thenReturn(Optional.of(stored));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        AuthResponse response = authService.refresh(raw, "5.6.7.8", "NewAgent");

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isNotBlank().isNotEqualTo(raw);
        assertThat(stored.getRevokedAt()).isNotNull();
        assertThat(stored.getReplacedBy()).isNotNull();

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        List<RefreshToken> saved = captor.getAllValues();
        RefreshToken rotated = saved.stream()
                .filter(t -> t.getId().equals(stored.getReplacedBy()))
                .findFirst().orElseThrow();
        assertThat(rotated.getFamilyId()).isEqualTo(stored.getFamilyId());
        assertThat(rotated.getTokenHash()).isEqualTo(Hashing.sha256Hex(response.refreshToken()));
        assertThat(rotated.getIpAddress()).isEqualTo("5.6.7.8");
        assertThat(rotated.getUserAgent()).isEqualTo("NewAgent");
        assertThat(rotated.getExpiresAt()).isAfter(Instant.now());
    }

    @Test
    void refreshTruncatesOverlongUserAgent() {
        String raw = "raw-refresh-token";
        RefreshToken stored = storedRefreshToken(raw);
        when(refreshTokenRepository.findByTokenHashForUpdate(Hashing.sha256Hex(raw)))
                .thenReturn(Optional.of(stored));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        String longAgent = "x".repeat(400);

        authService.refresh(raw, "5.6.7.8", longAgent);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .allSatisfy(t -> {
                    if (t.getUserAgent() != null) {
                        assertThat(t.getUserAgent()).hasSizeLessThanOrEqualTo(255);
                    }
                });
    }

    @Test
    void refreshReuseRevokesWholeTokenFamily() {
        String raw = "reused-token";
        RefreshToken stored = storedRefreshToken(raw);
        stored.setRevokedAt(Instant.now().minusSeconds(10));
        when(refreshTokenRepository.findByTokenHashForUpdate(Hashing.sha256Hex(raw)))
                .thenReturn(Optional.of(stored));

        Throwable thrown = catchThrowable(() -> authService.refresh(raw, "ip", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("REFRESH_REUSED");
        verify(refreshTokenRepository).revokeFamily(eq(stored.getFamilyId()), any(Instant.class));
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshExpiredTokenIsRevokedAndRejected() {
        String raw = "expired-token";
        RefreshToken stored = storedRefreshToken(raw);
        stored.setExpiresAt(Instant.now().minusSeconds(1));
        when(refreshTokenRepository.findByTokenHashForUpdate(Hashing.sha256Hex(raw)))
                .thenReturn(Optional.of(stored));

        Throwable thrown = catchThrowable(() -> authService.refresh(raw, "ip", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("REFRESH_EXPIRED");
        assertThat(stored.getRevokedAt()).isNotNull();
        verify(refreshTokenRepository).save(stored);
        verify(refreshTokenRepository, never()).revokeFamily(any(), any());
    }

    @Test
    void refreshUnknownTokenIsRejected() {
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.refresh("unknown", "ip", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("REFRESH_INVALID");
        verify(refreshTokenRepository, never()).revokeFamily(any(), any());
    }

    @Test
    void refreshRejectsMissingUser() {
        String raw = "token";
        RefreshToken stored = storedRefreshToken(raw);
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(stored));
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.refresh(raw, "ip", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("REFRESH_INVALID");
        verify(refreshTokenRepository, never()).save(any());
    }

    @Test
    void refreshRejectsDisabledUserAndRevokesFamily() {
        String raw = "token";
        RefreshToken stored = storedRefreshToken(raw);
        user.setStatus(User.Status.DISABLED);
        when(refreshTokenRepository.findByTokenHashForUpdate(anyString())).thenReturn(Optional.of(stored));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        Throwable thrown = catchThrowable(() -> authService.refresh(raw, "ip", "UA"));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("ACCOUNT_DISABLED");
        verify(refreshTokenRepository).revokeFamily(eq(stored.getFamilyId()), any(Instant.class));
        verify(refreshTokenRepository, never()).save(any());
    }

    // ---------- logout ----------

    @Test
    void logoutRevokesFamilyForKnownToken() {
        String raw = "logout-token";
        RefreshToken stored = storedRefreshToken(raw);
        when(refreshTokenRepository.findByTokenHash(Hashing.sha256Hex(raw))).thenReturn(Optional.of(stored));

        authService.logout(raw);

        verify(refreshTokenRepository).revokeFamily(eq(stored.getFamilyId()), any(Instant.class));
    }

    @Test
    void logoutIgnoresBlankAndUnknownTokens() {
        authService.logout(null);
        authService.logout("   ");
        verifyNoInteractions(refreshTokenRepository);

        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());
        authService.logout("unknown");
        verify(refreshTokenRepository, never()).revokeFamily(any(), any());
    }

    // ---------- forgotPassword ----------

    @Test
    void forgotPasswordForUnknownEmailReturnsGenericMessageWithoutPersisting() {
        when(userRepository.findByEmailIgnoreCase("ghost@example.com")).thenReturn(Optional.empty());

        MessageResponse response = authService.forgotPassword(new ForgotPasswordRequest("ghost@example.com"));

        assertThat(response.message()).isEqualTo(
                "If an account exists for that email, a password reset link has been sent.");
        assertThat(response.resetToken()).isNull();
        verify(passwordResetTokenRepository, never()).save(any());
        verify(outboxEventRepository, never()).save(any());
    }

    @Test
    void forgotPasswordForActiveUserStoresHashedTokenAndInvalidatesOldOnes() {
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        MessageResponse response = authService.forgotPassword(
                new ForgotPasswordRequest("  Ada@Example.com "));

        assertThat(response.resetToken()).isNull();
        assertThat(response.message()).startsWith("If an account exists");
        verify(passwordResetTokenRepository).invalidateAllForUser(eq(userId), any(Instant.class));

        ArgumentCaptor<PasswordResetToken> captor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(passwordResetTokenRepository).save(captor.capture());
        PasswordResetToken token = captor.getValue();
        assertThat(token.getUserId()).isEqualTo(userId);
        assertThat(token.getTokenHash()).hasSize(64);
        assertThat(token.getUsedAt()).isNull();
        assertThat(token.getExpiresAt()).isAfter(Instant.now().plus(Duration.ofMinutes(29)));

        ArgumentCaptor<OutboxEvent> outbox = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outbox.capture());
        assertThat(outbox.getValue().getEventType()).isEqualTo("PASSWORD_RESET_REQUESTED");
        assertThat(outbox.getValue().getPayload().get("tokenHash")).isEqualTo(token.getTokenHash());
    }

    @Test
    void forgotPasswordExposesRawTokenOnlyWhenConfigured() {
        properties.getPasswordReset().setExposeToken(true);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        MessageResponse response = authService.forgotPassword(new ForgotPasswordRequest("ada@example.com"));

        assertThat(response.resetToken()).isNotBlank();
        ArgumentCaptor<PasswordResetToken> captor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(passwordResetTokenRepository).save(captor.capture());
        assertThat(captor.getValue().getTokenHash()).isEqualTo(Hashing.sha256Hex(response.resetToken()));
        assertThat(captor.getValue().getTokenHash()).isNotEqualTo(response.resetToken());
    }

    @Test
    void forgotPasswordSkipsDisabledUsersSilently() {
        user.setStatus(User.Status.DISABLED);
        when(userRepository.findByEmailIgnoreCase("ada@example.com")).thenReturn(Optional.of(user));

        MessageResponse response = authService.forgotPassword(new ForgotPasswordRequest("ada@example.com"));

        assertThat(response.resetToken()).isNull();
        verify(passwordResetTokenRepository, never()).save(any());
        verify(passwordResetTokenRepository, never()).invalidateAllForUser(any(), any());
        verify(outboxEventRepository, never()).save(any());
    }

    // ---------- resetPassword ----------

    @Test
    void resetPasswordUpdatesPasswordUsesTokenAndRevokesSessions() {
        String raw = "reset-raw-token";
        PasswordResetToken token = resetToken(raw);
        user.setFailedLoginCount(4);
        user.setLockedUntil(Instant.now().plusSeconds(60));
        when(passwordResetTokenRepository.findByTokenHash(Hashing.sha256Hex(raw))).thenReturn(Optional.of(token));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        MessageResponse response = authService.resetPassword(
                new ResetPasswordRequest(raw, "brand-new-password-1"));

        assertThat(response.message()).isEqualTo("Your password has been reset. You can now sign in.");
        assertThat(user.getPasswordHash()).isEqualTo("encoded:brand-new-password-1");
        assertThat(user.getFailedLoginCount()).isZero();
        assertThat(user.getLockedUntil()).isNull();
        assertThat(token.getUsedAt()).isNotNull();
        verify(userRepository).save(user);
        verify(passwordResetTokenRepository).save(token);
        verify(passwordResetTokenRepository).invalidateAllForUser(eq(userId), any(Instant.class));
        verify(refreshTokenRepository).revokeAllForUser(eq(userId), any(Instant.class));
    }

    @Test
    void resetPasswordClearsTemporaryLockoutButNotAdministrativeLock() {
        String raw = "reset-raw-token";
        PasswordResetToken token = resetToken(raw);
        user.setStatus(User.Status.LOCKED);
        user.setLockedUntil(Instant.now().plusSeconds(60));
        when(passwordResetTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        authService.resetPassword(new ResetPasswordRequest(raw, "brand-new-password-1"));
        assertThat(user.getStatus()).isEqualTo(User.Status.ACTIVE);

        // Indefinite lock (no lockedUntil) must remain LOCKED.
        user.setStatus(User.Status.LOCKED);
        user.setLockedUntil(null);
        PasswordResetToken second = resetToken("second-raw");
        when(passwordResetTokenRepository.findByTokenHash(Hashing.sha256Hex("second-raw")))
                .thenReturn(Optional.of(second));

        authService.resetPassword(new ResetPasswordRequest("second-raw", "another-password-2"));
        assertThat(user.getStatus()).isEqualTo(User.Status.LOCKED);
    }

    @Test
    void resetPasswordRejectsUnknownToken() {
        when(passwordResetTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.resetPassword(
                new ResetPasswordRequest("missing", "brand-new-password-1")));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("RESET_INVALID");
        verify(userRepository, never()).save(any());
        verify(refreshTokenRepository, never()).revokeAllForUser(any(), any());
    }

    @Test
    void resetPasswordRejectsAlreadyUsedToken() {
        PasswordResetToken token = resetToken("used-raw");
        token.setUsedAt(Instant.now().minusSeconds(5));
        when(passwordResetTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));

        Throwable thrown = catchThrowable(() -> authService.resetPassword(
                new ResetPasswordRequest("used-raw", "brand-new-password-1")));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("RESET_INVALID");
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordRejectsExpiredToken() {
        PasswordResetToken token = resetToken("expired-raw");
        token.setExpiresAt(Instant.now().minusSeconds(1));
        when(passwordResetTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));

        Throwable thrown = catchThrowable(() -> authService.resetPassword(
                new ResetPasswordRequest("expired-raw", "brand-new-password-1")));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("RESET_INVALID");
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPasswordRejectsMissingUser() {
        PasswordResetToken token = resetToken("orphan-raw");
        when(passwordResetTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(token));
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        Throwable thrown = catchThrowable(() -> authService.resetPassword(
                new ResetPasswordRequest("orphan-raw", "brand-new-password-1")));

        assertThat(thrown).isInstanceOf(UnauthorizedException.class);
        assertThat(((ApiException) thrown).getCode()).isEqualTo("RESET_INVALID");
        verify(userRepository, never()).save(any());
    }

    // ---------- userIdFromAccessToken ----------

    @Test
    void userIdFromAccessTokenExtractsSubject() {
        Claims claims = mock(Claims.class);
        when(jwtService.parseAccessToken("token")).thenReturn(claims);
        when(claims.getSubject()).thenReturn(userId.toString());

        assertThat(authService.userIdFromAccessToken("token")).isEqualTo(userId);
    }

    @Test
    void userIdFromAccessTokenReturnsNullForMalformedSubjectOrJwtErrors() {
        Claims claims = mock(Claims.class);
        when(jwtService.parseAccessToken("token")).thenReturn(claims);
        when(claims.getSubject()).thenReturn("not-a-uuid");

        assertThat(authService.userIdFromAccessToken("token")).isNull();

        when(jwtService.parseAccessToken("bad")).thenThrow(new JwtException("bad token"));
        assertThat(authService.userIdFromAccessToken("bad")).isNull();
    }

    private RefreshToken storedRefreshToken(String raw) {
        RefreshToken token = new RefreshToken();
        token.setId(UUID.randomUUID());
        token.setUserId(userId);
        token.setTokenHash(Hashing.sha256Hex(raw));
        token.setFamilyId(UUID.randomUUID());
        token.setExpiresAt(Instant.now().plus(Duration.ofDays(7)));
        return token;
    }

    private PasswordResetToken resetToken(String raw) {
        PasswordResetToken token = new PasswordResetToken();
        token.setId(UUID.randomUUID());
        token.setUserId(userId);
        token.setTokenHash(Hashing.sha256Hex(raw));
        token.setExpiresAt(Instant.now().plus(Duration.ofMinutes(30)));
        return token;
    }
}
