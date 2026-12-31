package com.urbancart.product.repository;

import com.urbancart.product.entity.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {
    Optional<Product> findBySlugIgnoreCase(String slug);

    Optional<Product> findByIdAndActiveTrue(UUID id);

    Optional<Product> findBySlugAndActiveTrue(String slug);

    boolean existsBySlugIgnoreCase(String slug);

    long countByCategoryIdAndActiveTrue(Long categoryId);

    long countByBrandIdAndActiveTrue(Long brandId);

    long countByActiveTrue();

    boolean existsByCategoryId(Long categoryId);

    boolean existsByBrandId(Long brandId);
}
