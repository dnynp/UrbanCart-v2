package com.urbancart.admin.controller;

import com.urbancart.admin.dto.AdminDtos.DashboardResponse;
import com.urbancart.admin.service.DashboardService;
import com.urbancart.common.response.ApiResponse;
import com.urbancart.common.response.ApiResponse.PageMeta;
import com.urbancart.review.dto.ReviewDtos.ReviewResponse;
import com.urbancart.review.service.ReviewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminInsightsController {
    private final DashboardService dashboardService;
    private final ReviewService reviewService;

    @GetMapping("/dashboard")
    public ApiResponse<DashboardResponse> dashboard() {
        return ApiResponse.ok(dashboardService.dashboard());
    }

    @GetMapping("/reviews")
    public ApiResponse<List<ReviewResponse>> reviews(@RequestParam(required = false) String status,
                                                     @RequestParam(defaultValue = "0") int page,
                                                     @RequestParam(defaultValue = "20") int size) {
        Page<ReviewResponse> result = reviewService.adminList(status, page, size);
        return ApiResponse.ok(result.getContent(), PageMeta.of(result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages()));
    }

    @PatchMapping("/reviews/{id}")
    public ApiResponse<ReviewResponse> moderate(@PathVariable java.util.UUID id,
                                                @Valid @RequestBody ModerateRequest request) {
        return ApiResponse.ok(reviewService.moderate(id, request.status()));
    }

    public record ModerateRequest(
            @Pattern(regexp = "(?i)^(APPROVED|REJECTED)$", message = "Status must be APPROVED or REJECTED") String status
    ) {
    }
}
