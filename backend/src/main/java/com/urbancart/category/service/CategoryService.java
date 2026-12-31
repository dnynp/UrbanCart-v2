package com.urbancart.category.service;

import com.urbancart.category.dto.CategoryDtos.CategoryRequest;
import com.urbancart.category.dto.CategoryDtos.CategoryResponse;
import com.urbancart.category.entity.Category;
import com.urbancart.category.repository.CategoryRepository;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.util.Money;
import com.urbancart.product.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CategoryService {
    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public List<CategoryResponse> list() {
        return categoryRepository.findAll().stream()
                .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public CategoryResponse get(Long id) {
        return toResponse(require(id));
    }

    @Transactional
    public CategoryResponse create(CategoryRequest request) {
        String name = request.name().trim();
        String slug = request.slug() == null || request.slug().isBlank() ? Money.slugify(name) : Money.slugify(request.slug());
        if (categoryRepository.existsBySlugIgnoreCase(slug)) {
            throw new ConflictException("CATEGORY_EXISTS", "A category with this slug already exists.");
        }
        if (categoryRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("CATEGORY_EXISTS", "A category with this name already exists.");
        }
        Category category = new Category();
        category.setName(name);
        category.setSlug(slug);
        category.setDescription(request.description());
        category.setImageUrl(request.imageUrl());
        return toResponse(categoryRepository.save(category));
    }

    @Transactional
    public CategoryResponse update(Long id, CategoryRequest request) {
        Category category = require(id);
        String name = request.name().trim();
        String slug = request.slug() == null || request.slug().isBlank() ? Money.slugify(name) : Money.slugify(request.slug());
        categoryRepository.findBySlugIgnoreCase(slug).filter(other -> !other.getId().equals(id)).ifPresent(other -> {
            throw new ConflictException("CATEGORY_EXISTS", "A category with this slug already exists.");
        });
        category.setName(name);
        category.setSlug(slug);
        category.setDescription(request.description());
        category.setImageUrl(request.imageUrl());
        return toResponse(categoryRepository.save(category));
    }

    @Transactional
    public void delete(Long id) {
        Category category = require(id);
        if (productRepository.existsByCategoryId(id)) {
            throw new ConflictException("CATEGORY_IN_USE", "Move or delete this category's products first.");
        }
        categoryRepository.delete(category);
    }

    private Category require(Long id) {
        return categoryRepository.findById(id).orElseThrow(() -> new NotFoundException("Category not found."));
    }

    private CategoryResponse toResponse(Category category) {
        return new CategoryResponse(category.getId(), category.getName(), category.getSlug(), category.getDescription(),
                category.getImageUrl(), productRepository.countByCategoryIdAndActiveTrue(category.getId()));
    }
}
