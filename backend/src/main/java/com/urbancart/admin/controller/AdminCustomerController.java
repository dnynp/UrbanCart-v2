package com.urbancart.admin.controller;

import com.urbancart.admin.dto.AdminDtos.CustomerResponse;
import com.urbancart.admin.dto.AdminDtos.CustomerStatusRequest;
import com.urbancart.admin.service.AdminUserService;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.security.SecurityUtils;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/customers")
@RequiredArgsConstructor
public class AdminCustomerController {
    private final AdminUserService adminUserService;

    @GetMapping
    public ApiResponse<List<CustomerResponse>> list(@RequestParam(required = false) String search,
                                                    @RequestParam(required = false) String role,
                                                    @RequestParam(required = false) String status,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        Page<CustomerResponse> result = adminUserService.list(search, role, status, page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @GetMapping("/{id}")
    public ApiResponse<CustomerResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(adminUserService.get(id));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<CustomerResponse> updateStatus(@PathVariable UUID id,
                                                      @Valid @RequestBody CustomerStatusRequest request) {
        return ApiResponse.ok(adminUserService.updateStatus(SecurityUtils.requireUserId(), id, request));
    }
}
