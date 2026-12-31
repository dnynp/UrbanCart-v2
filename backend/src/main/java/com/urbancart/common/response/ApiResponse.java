package com.urbancart.common.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Uniform response envelope for every REST endpoint.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        T data,
        ApiError error,
        PageMeta meta,
        Instant timestamp
) {
    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, null, Instant.now());
    }

    public static <T> ApiResponse<T> ok(T data, PageMeta meta) {
        return new ApiResponse<>(true, data, null, meta, Instant.now());
    }

    public static ApiResponse<Void> ok() {
        return new ApiResponse<>(true, null, null, null, Instant.now());
    }

    public static ApiResponse<Void> error(String code, String message, List<FieldIssue> details) {
        return new ApiResponse<>(false, null, new ApiError(code, message, details), null, Instant.now());
    }

    public record ApiError(String code, String message, List<FieldIssue> details) {
    }

    public record FieldIssue(String field, String message) {
    }

    public record PageMeta(int page, int size, long totalElements, int totalPages, boolean hasNext) {
        public static PageMeta of(int page, int size, long totalElements, int totalPages) {
            return new PageMeta(page, size, totalElements, totalPages, page + 1 < totalPages);
        }
    }
}
