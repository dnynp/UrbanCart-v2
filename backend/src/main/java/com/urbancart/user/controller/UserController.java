package com.urbancart.user.controller;

import com.urbancart.auth.dto.AuthDtos.UserResponse;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.security.SecurityUtils;
import com.urbancart.user.dto.UserDtos.*;
import com.urbancart.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @GetMapping("/users/me")
    public ApiResponse<UserResponse> me() {
        return ApiResponse.ok(userService.getMe(SecurityUtils.requireUserId()));
    }

    @PutMapping("/users/me")
    public ApiResponse<UserResponse> updateMe(@Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.ok(userService.updateProfile(SecurityUtils.requireUserId(), request));
    }

    @PutMapping("/users/me/password")
    public ApiResponse<MessageResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(SecurityUtils.requireUserId(), request);
        return ApiResponse.ok(new MessageResponse("Password updated. Please sign in again."));
    }

    @GetMapping("/addresses")
    public ApiResponse<List<AddressResponse>> listAddresses() {
        return ApiResponse.ok(userService.listAddresses(SecurityUtils.requireUserId()));
    }

    @PostMapping("/addresses")
    public ResponseEntity<ApiResponse<AddressResponse>> createAddress(@Valid @RequestBody AddressRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(userService.createAddress(SecurityUtils.requireUserId(), request)));
    }

    @GetMapping("/addresses/{id}")
    public ApiResponse<AddressResponse> getAddress(@PathVariable UUID id) {
        return ApiResponse.ok(userService.getAddress(SecurityUtils.requireUserId(), id));
    }

    @PutMapping("/addresses/{id}")
    public ApiResponse<AddressResponse> updateAddress(@PathVariable UUID id, @Valid @RequestBody AddressRequest request) {
        return ApiResponse.ok(userService.updateAddress(SecurityUtils.requireUserId(), id, request));
    }

    @DeleteMapping("/addresses/{id}")
    public ApiResponse<Void> deleteAddress(@PathVariable UUID id) {
        userService.deleteAddress(SecurityUtils.requireUserId(), id);
        return ApiResponse.ok();
    }

    @PostMapping("/addresses/{id}/default")
    public ApiResponse<AddressResponse> setDefault(@PathVariable UUID id) {
        return ApiResponse.ok(userService.setDefault(SecurityUtils.requireUserId(), id));
    }

    public record MessageResponse(String message) {
    }
}
