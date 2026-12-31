package com.urbancart.user.service;

import com.urbancart.auth.dto.AuthDtos.UserResponse;
import com.urbancart.auth.repository.RefreshTokenRepository;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.user.dto.UserDtos.*;
import com.urbancart.user.entity.Address;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.AddressRepository;
import com.urbancart.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final AddressRepository addressRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenRepository refreshTokenRepository;

    @Transactional(readOnly = true)
    public UserResponse getMe(UUID userId) {
        return UserResponse.from(requireUser(userId));
    }

    @Transactional
    public UserResponse updateProfile(UUID userId, UpdateProfileRequest request) {
        User user = requireUser(userId);
        String email = request.email().trim().toLowerCase();
        userRepository.findByEmailIgnoreCase(email)
                .filter(other -> !other.getId().equals(userId))
                .ifPresent(other -> {
                    throw new ConflictException("EMAIL_TAKEN", "That email address is already in use.");
                });
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setEmail(email);
        user.setPhone(request.phone() == null || request.phone().isBlank() ? null : request.phone().trim());
        return UserResponse.from(userRepository.save(user));
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = requireUser(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("INVALID_PASSWORD", "Your current password is incorrect.");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(userId, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<AddressResponse> listAddresses(UUID userId) {
        return addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(userId).stream()
                .map(AddressResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public AddressResponse getAddress(UUID userId, UUID addressId) {
        return AddressResponse.from(requireAddress(userId, addressId));
    }

    @Transactional
    public AddressResponse createAddress(UUID userId, AddressRequest request) {
        User user = requireUser(userId);
        long existing = addressRepository.countByUserId(userId);
        boolean makeDefault = Boolean.TRUE.equals(request.isDefault()) || existing == 0;
        if (makeDefault) clearDefaults(userId);
        Address address = new Address();
        address.setUser(user);
        apply(address, request);
        address.setDefault(makeDefault);
        return AddressResponse.from(addressRepository.save(address));
    }

    @Transactional
    public AddressResponse updateAddress(UUID userId, UUID addressId, AddressRequest request) {
        Address address = requireAddress(userId, addressId);
        boolean makeDefault = Boolean.TRUE.equals(request.isDefault());
        if (makeDefault && !address.isDefault()) {
            clearDefaults(userId);
            address.setDefault(true);
        } else if (!makeDefault && address.isDefault()) {
            // Keep the only/first address as default; otherwise allow demotion only if another exists.
            long count = addressRepository.countByUserId(userId);
            if (count > 1) {
                address.setDefault(false);
                addressRepository.flush();
                promoteFirst(userId);
            }
        }
        apply(address, request);
        return AddressResponse.from(addressRepository.save(address));
    }

    @Transactional
    public AddressResponse setDefault(UUID userId, UUID addressId) {
        Address address = requireAddress(userId, addressId);
        clearDefaults(userId);
        address.setDefault(true);
        return AddressResponse.from(addressRepository.save(address));
    }

    @Transactional
    public void deleteAddress(UUID userId, UUID addressId) {
        Address address = requireAddress(userId, addressId);
        boolean wasDefault = address.isDefault();
        addressRepository.delete(address);
        addressRepository.flush();
        if (wasDefault) promoteFirst(userId);
    }

    @Transactional(readOnly = true)
    public Address requireOwnedAddress(UUID userId, UUID addressId) {
        return requireAddress(userId, addressId);
    }

    private void clearDefaults(UUID userId) {
        List<Address> defaults = addressRepository.findByUserIdAndIsDefaultTrue(userId);
        defaults.forEach(address -> address.setDefault(false));
        addressRepository.saveAll(defaults);
        addressRepository.flush();
    }

    private void promoteFirst(UUID userId) {
        List<Address> remaining = addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(userId);
        if (!remaining.isEmpty()) {
            Address next = remaining.get(0);
            next.setDefault(true);
            addressRepository.save(next);
        }
    }

    private void apply(Address address, AddressRequest request) {
        address.setLabel(request.label() == null || request.label().isBlank() ? "Home" : request.label().trim());
        address.setFullName(request.fullName().trim());
        address.setPhone(request.phone().trim());
        address.setLine1(request.line1().trim());
        address.setLine2(request.line2() == null || request.line2().isBlank() ? null : request.line2().trim());
        address.setCity(request.city().trim());
        address.setState(request.state().trim());
        address.setPostalCode(request.postalCode().trim());
        address.setCountry(request.country().trim());
    }

    private Address requireAddress(UUID userId, UUID addressId) {
        return addressRepository.findByIdAndUserId(addressId, userId)
                .orElseThrow(() -> new NotFoundException("Address not found."));
    }

    private User requireUser(UUID userId) {
        return userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
    }
}
