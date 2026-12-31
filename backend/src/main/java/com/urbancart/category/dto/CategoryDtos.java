package com.urbancart.category.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class CategoryDtos {
    private CategoryDtos() {
    }

    public record CategoryResponse(Long id, String name, String slug, String description, String imageUrl, long productCount) {
    }

    public record CategoryRequest(
            @NotBlank @Size(max = 80) String name,
            @Size(max = 90) String slug,
            String description,
            @Size(max = 500) String imageUrl
    ) {
    }
}
