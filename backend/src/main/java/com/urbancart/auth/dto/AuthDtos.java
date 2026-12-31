package com.urbancart.auth.dto;

import com.urbancart.user.entity.User;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AuthDtos {
    private AuthDtos() {
    }

    public static final String PASSWORD_REGEX = "^(?=.*[A-Za-z])(?=.*\\d).{8,72}$";
    public static final String PASSWORD_MESSAGE = "Password must be 8-72 characters and include at least one letter and one number";

    public record RegisterRequest(
            @NotBlank @Size(max = 80) String firstName,
            @NotBlank @Size(max = 80) String lastName,
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String password,
            @Size(max = 32) String phone
    ) {
    }

    public record LoginRequest(
            @NotBlank @Email @Size(max = 320) String email,
            @NotBlank @Size(max = 200) String password
    ) {
    }

    public record RefreshRequest(@NotBlank @Size(max = 500) String refreshToken) {
    }

    public record LogoutRequest(@Size(max = 500) String refreshToken) {
    }

    public record ForgotPasswordRequest(@NotBlank @Email @Size(max = 320) String email) {
    }

    public record ResetPasswordRequest(
            @NotBlank @Size(max = 500) String token,
            @NotBlank @Pattern(regexp = PASSWORD_REGEX, message = PASSWORD_MESSAGE) String newPassword
    ) {
    }

    public record UserResponse(
            UUID id, String email, String firstName, String lastName, String fullName,
            String phone, String role, String status, boolean emailVerified, Instant createdAt
    ) {
        public static UserResponse from(User user) {
            return new UserResponse(user.getId(), user.getEmail(), user.getFirstName(), user.getLastName(),
                    user.fullName(), user.getPhone(), user.getRole().getName(), user.getStatus().name(),
                    user.isEmailVerified(), user.getCreatedAt());
        }
    }

    public record AuthResponse(
            String accessToken, String refreshToken, String tokenType, long expiresIn, UserResponse user
    ) {
    }

    public record MessageResponse(String message, String resetToken) {
        public MessageResponse(String message) {
            this(message, null);
        }
    }
}
