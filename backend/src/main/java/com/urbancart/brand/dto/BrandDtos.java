package com.urbancart.brand.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class BrandDtos {
    private BrandDtos() {
    }

    public record BrandRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 140) String slug,
            @Size(max = 500) String logoUrl
    ) {
    }

    public record BrandResponse(Long id, String name, String slug, String logoUrl, long productCount) {
    }
}
