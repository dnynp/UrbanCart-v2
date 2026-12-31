package com.urbancart.brand.service;

import com.urbancart.brand.dto.BrandDtos.BrandRequest;
import com.urbancart.brand.dto.BrandDtos.BrandResponse;
import com.urbancart.brand.entity.Brand;
import com.urbancart.brand.repository.BrandRepository;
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
public class BrandService {
    private final BrandRepository brandRepository;
    private final ProductRepository productRepository;

    @Transactional(readOnly = true)
    public List<BrandResponse> list() {
        return brandRepository.findAll().stream()
                .sorted((a, b) -> a.getName().compareToIgnoreCase(b.getName()))
                .map(this::toResponse).toList();
    }

    @Transactional
    public BrandResponse create(BrandRequest request) {
        String name = request.name().trim();
        String slug = request.slug() == null || request.slug().isBlank() ? Money.slugify(name) : Money.slugify(request.slug());
        if (brandRepository.existsBySlugIgnoreCase(slug) || brandRepository.existsByNameIgnoreCase(name)) {
            throw new ConflictException("BRAND_EXISTS", "A brand with this name or slug already exists.");
        }
        Brand brand = new Brand();
        brand.setName(name);
        brand.setSlug(slug);
        brand.setLogoUrl(request.logoUrl());
        return toResponse(brandRepository.save(brand));
    }

    @Transactional
    public BrandResponse update(Long id, BrandRequest request) {
        Brand brand = brandRepository.findById(id).orElseThrow(() -> new NotFoundException("Brand not found."));
        String name = request.name().trim();
        String slug = request.slug() == null || request.slug().isBlank() ? Money.slugify(name) : Money.slugify(request.slug());
        brandRepository.findBySlugIgnoreCase(slug).filter(other -> !other.getId().equals(id)).ifPresent(other -> {
            throw new ConflictException("BRAND_EXISTS", "A brand with this slug already exists.");
        });
        brand.setName(name);
        brand.setSlug(slug);
        brand.setLogoUrl(request.logoUrl());
        return toResponse(brandRepository.save(brand));
    }

    @Transactional
    public void delete(Long id) {
        Brand brand = brandRepository.findById(id).orElseThrow(() -> new NotFoundException("Brand not found."));
        if (productRepository.existsByBrandId(id)) {
            throw new ConflictException("BRAND_IN_USE", "Move or delete this brand's products first.");
        }
        brandRepository.delete(brand);
    }

    private BrandResponse toResponse(Brand brand) {
        return new BrandResponse(brand.getId(), brand.getName(), brand.getSlug(), brand.getLogoUrl(),
                productRepository.countByBrandIdAndActiveTrue(brand.getId()));
    }
}
