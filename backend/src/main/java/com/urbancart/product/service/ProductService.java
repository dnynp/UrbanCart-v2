package com.urbancart.product.service;

import com.urbancart.common.exception.NotFoundException;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.product.dto.ProductDtos.ProductDetail;
import com.urbancart.product.dto.ProductDtos.ProductSummary;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.product.repository.ProductRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ProductService {
    private final ProductRepository productRepository;
    private final ProductMapper productMapper;

    @Transactional(readOnly = true)
    public Page<ProductSummary> search(ProductQuery query) {
        int page = Math.max(0, query.page());
        int size = Math.min(60, Math.max(1, query.size()));
        Pageable pageable = PageRequest.of(page, size, sortOf(query.sort()));
        Specification<Product> spec = buildSpec(query, true);
        Page<Product> result = productRepository.findAll(spec, pageable);
        return result.map(productMapper::toSummary);
    }

    @Transactional(readOnly = true)
    public ProductDetail getPublic(String idOrSlug) {
        return productMapper.toDetail(findPublic(idOrSlug));
    }

    @Transactional(readOnly = true)
    public Product findPublic(String idOrSlug) {
        Product product = findAny(idOrSlug);
        if (!product.isActive()) {
            throw new NotFoundException("Product not found.");
        }
        return product;
    }

    @Transactional(readOnly = true)
    public Product findAny(String idOrSlug) {
        UUID id = parseUuid(idOrSlug);
        Product product = id != null
                ? productRepository.findById(id).orElse(null)
                : productRepository.findBySlugIgnoreCase(idOrSlug).orElse(null);
        if (product == null) {
            throw new NotFoundException("Product not found.");
        }
        return product;
    }

    public static Specification<Product> buildSpec(ProductQuery query, boolean publicOnly) {
        return (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (publicOnly) {
                predicates.add(cb.isTrue(root.get("active")));
            }
            if (query.search() != null && !query.search().isBlank()) {
                String pattern = "%" + query.search().trim().toLowerCase(Locale.ROOT) + "%";
                Join<Product, ?> brand = root.join("brand");
                Join<Product, ?> category = root.join("category");
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("name")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("tagline"), "")), pattern),
                        cb.like(cb.lower(root.get("description")), pattern),
                        cb.like(cb.lower(brand.get("name")), pattern),
                        cb.like(cb.lower(category.get("name")), pattern)
                ));
            }
            if (query.category() != null && !query.category().isBlank()) {
                String value = query.category().trim();
                Join<Product, ?> category = root.join("category");
                predicates.add(cb.or(
                        cb.equal(cb.lower(category.get("slug")), value.toLowerCase(Locale.ROOT)),
                        cb.equal(cb.lower(category.get("name")), value.toLowerCase(Locale.ROOT))));
            }
            if (query.brand() != null && !query.brand().isBlank()) {
                String value = query.brand().trim();
                Join<Product, ?> brand = root.join("brand");
                predicates.add(cb.or(
                        cb.equal(cb.lower(brand.get("slug")), value.toLowerCase(Locale.ROOT)),
                        cb.equal(cb.lower(brand.get("name")), value.toLowerCase(Locale.ROOT))));
            }
            if (query.minPrice() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("price"), query.minPrice()));
            }
            if (query.maxPrice() != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("price"), query.maxPrice()));
            }
            if (query.minRating() != null && query.minRating().signum() > 0) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("rating"), query.minRating()));
            }
            if (Boolean.TRUE.equals(query.featured())) {
                predicates.add(cb.isTrue(root.get("featured")));
            }
            if (Boolean.TRUE.equals(query.newArrival())) {
                predicates.add(cb.isTrue(root.get("newArrival")));
            }
            if (Boolean.TRUE.equals(query.inStock())) {
                Subquery<UUID> sub = cq.subquery(UUID.class);
                Root<ProductVariant> variant = sub.from(ProductVariant.class);
                Join<ProductVariant, Inventory> inventory = variant.join("inventory");
                sub.select(variant.get("id")).where(
                        cb.equal(variant.get("product"), root),
                        cb.isTrue(variant.get("active")),
                        cb.greaterThan(cb.diff(inventory.get("quantity"), inventory.get("reservedQuantity")),
                                cb.literal(0)));
                predicates.add(cb.exists(sub));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    public static Sort sortOf(String sort) {
        return switch (sort == null ? "" : sort) {
            case "price-asc" -> Sort.by(Sort.Order.asc("price"), Sort.Order.asc("name"));
            case "price-desc" -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("name"));
            case "rating" -> Sort.by(Sort.Order.desc("rating"), Sort.Order.desc("reviewCount"));
            case "name" -> Sort.by(Sort.Order.asc("name"));
            case "newest" -> Sort.by(Sort.Order.desc("createdAt"));
            case "bestselling" -> Sort.by(Sort.Order.desc("reviewCount"));
            default -> Sort.by(Sort.Order.desc("featured"), Sort.Order.desc("rating"), Sort.Order.desc("createdAt"));
        };
    }

    public static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public record ProductQuery(
            String search, String category, String brand, BigDecimal minPrice, BigDecimal maxPrice,
            BigDecimal minRating, Boolean inStock, Boolean featured, Boolean newArrival, String sort,
            int page, int size
    ) {
    }
}
