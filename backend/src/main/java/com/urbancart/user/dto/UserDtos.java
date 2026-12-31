package com.urbancart.user.dto;

import com.urbancart.user.entity.Address;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.UUID;

public final class UserDtos {
    private UserDtos() {
    }

    public record UpdateProfileRequest(
            @NotBlank @Size(max = 80) String firstName,
            @NotBlank @Size(max = 80) String lastName,
            @NotBlank @Email @Size(max = 320) String email,
            @Size(max = 32) String phone
    ) {
    }

    public record ChangePasswordRequest(
            @NotBlank String currentPassword,
            @NotBlank @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*\\d).{8,72}$",
                    message = "Password must be 8-72 characters and include at least one letter and one number") String newPassword
    ) {
    }

    public record AddressRequest(
            @Size(max = 40) String label,
            @NotBlank @Size(max = 160) String fullName,
            @NotBlank @Size(max = 32) @Pattern(regexp = "^[+0-9()\\-\\s]{7,32}$", message = "Enter a valid phone number") String phone,
            @NotBlank @Size(max = 200) String line1,
            @Size(max = 200) String line2,
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 100) String state,
            @NotBlank @Size(max = 24) String postalCode,
            @NotBlank @Size(max = 80) String country,
            Boolean isDefault
    ) {
    }

    public record AddressResponse(
            UUID id, String label, String fullName, String phone, String line1, String line2,
            String city, String state, String postalCode, String country, boolean isDefault, Instant createdAt
    ) {
        public static AddressResponse from(Address address) {
            return new AddressResponse(address.getId(), address.getLabel(), address.getFullName(), address.getPhone(),
                    address.getLine1(), address.getLine2(), address.getCity(), address.getState(),
                    address.getPostalCode(), address.getCountry(), address.isDefault(), address.getCreatedAt());
        }
    }
}
