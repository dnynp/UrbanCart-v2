package com.urbancart.product.service;

import com.urbancart.brand.entity.Brand;
import com.urbancart.brand.repository.BrandRepository;
import com.urbancart.category.entity.Category;
import com.urbancart.category.repository.CategoryRepository;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.util.Money;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.product.dto.ProductDtos.*;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductImage;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.product.repository.ProductRepository;
import com.urbancart.product.repository.ProductVariantRepository;
import com.urbancart.product.service.ProductService.ProductQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
@RequiredArgsConstructor
public class ProductAdminService {
    private final ProductRepository productRepository;
    private final ProductVariantRepository variantRepository;
    private final InventoryRepository inventoryRepository;
    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;
    private final ProductMapper productMapper;

    @Transactional(readOnly = true)
    public Page<ProductSummary> search(ProductQuery query) {
        int page = Math.max(0, query.page());
        int size = Math.min(100, Math.max(1, query.size()));
        Sort sort = ProductService.sortOf(query.sort());
        return productRepository.findAll(ProductService.buildSpec(query, false),
                PageRequest.of(page, size, sort)).map(productMapper::toSummary);
    }

    @Transactional(readOnly = true)
    public ProductDetail get(UUID id) {
        return productMapper.toDetail(require(id));
    }

    @Transactional
    public ProductDetail create(ProductRequest request) {
        validatePricing(request);
        Product product = new Product();
        apply(product, request);
        product.setSlug(uniqueSlug(request.slug() == null || request.slug().isBlank() ? request.name() : request.slug(), null));
        product.setSeededRating(BigDecimal.ZERO);
        product.setSeededReviewCount(0);
        product.setRating(BigDecimal.ZERO);
        product.setReviewCount(0);
        replaceImages(product, request.images());
        Set<String> combos = new HashSet<>();
        List<VariantRequest> requests = request.variants() == null ? List.of() : request.variants();
        if (requests.isEmpty()) {
            throw new BadRequestException("VARIANTS_REQUIRED", "Add at least one variant so the product can be sold.");
        }
        for (VariantRequest variantRequest : requests) {
            ProductVariant variant = buildVariant(product, variantRequest, null, combos, 1);
            product.addVariant(variant);
        }
        product = productRepository.save(product);
        return productMapper.toDetail(product);
    }

    @Transactional
    public ProductDetail update(UUID id, ProductRequest request) {
        validatePricing(request);
        Product product = require(id);
        apply(product, request);
        String rawSlug = request.slug() == null || request.slug().isBlank() ? request.name() : request.slug();
        String slug = Money.slugify(rawSlug);
        if (slug.isBlank()) slug = "product";
        if (!slug.equals(product.getSlug())) {
            product.setSlug(uniqueSlug(slug, id));
        }
        replaceImages(product, request.images());

        Set<String> combos = new HashSet<>();
        Set<UUID> keptIds = new HashSet<>();
        List<VariantRequest> requests = request.variants() == null ? List.of() : request.variants();
        for (VariantRequest variantRequest : requests) {
            ProductVariant existing = null;
            if (variantRequest.id() != null) {
                existing = product.getVariants().stream().filter(v -> v.getId().equals(variantRequest.id()))
                        .findFirst().orElseThrow(() -> new BadRequestException("VARIANT_NOT_FOUND", "A variant does not belong to this product."));
                keptIds.add(existing.getId());
            }
            if (existing != null) {
                updateVariant(existing, variantRequest, combos);
            } else {
                ProductVariant variant = buildVariant(product, variantRequest, null, combos, product.getVariants().size() + 1);
                product.addVariant(variant);
            }
        }
        // Variants absent from the update are retired, never deleted, to keep order history intact.
        for (ProductVariant variant : product.getVariants()) {
            if (variant.getId() != null && !keptIds.contains(variant.getId()) && !requests.isEmpty()) {
                variant.setActive(false);
            }
        }
        product = productRepository.saveAndFlush(product);
        return productMapper.toDetail(product);
    }

    @Transactional
    public void delete(UUID id) {
        Product product = require(id);
        product.setActive(false);
        productRepository.save(product);
    }

    private void apply(Product product, ProductRequest request) {
        Category category = categoryRepository.findById(request.categoryId())
                .orElseThrow(() -> new BadRequestException("CATEGORY_NOT_FOUND", "Category not found."));
        Brand brand = brandRepository.findById(request.brandId())
                .orElseThrow(() -> new BadRequestException("BRAND_NOT_FOUND", "Brand not found."));
        if (request.compareAtPrice() != null && request.compareAtPrice().compareTo(request.price()) < 0) {
            throw new BadRequestException("INVALID_COMPARE_PRICE", "Compare-at price must be at least the selling price.");
        }
        product.setCategory(category);
        product.setBrand(brand);
        product.setName(request.name().trim());
        product.setTagline(request.tagline() == null ? null : request.tagline().trim());
        product.setDescription(request.description().trim());
        product.setPrice(Money.scale(request.price()));
        product.setCompareAtPrice(request.compareAtPrice() == null ? null : Money.scale(request.compareAtPrice()));
        product.setBadge(request.badge() == null || request.badge().isBlank() ? null : request.badge().trim());
        if (request.featured() != null) product.setFeatured(request.featured());
        if (request.newArrival() != null) product.setNewArrival(request.newArrival());
        if (request.active() != null) product.setActive(request.active());
        product.setFeatures(request.features() == null ? new ArrayList<>() : new ArrayList<>(request.features()));
        product.setSpecs(request.specs() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(request.specs()));
    }

    private void replaceImages(Product product, List<String> urls) {
        product.clearImages();
        productRepository.flush();
        if (urls == null) return;
        int order = 0;
        for (String url : urls) {
            if (url == null || url.isBlank()) continue;
            String trimmed = url.trim();
            if (!(trimmed.startsWith("/") || trimmed.startsWith("https://") || trimmed.startsWith("http://"))) {
                throw new BadRequestException("INVALID_IMAGE_URL", "Image URLs must be relative paths or http(s) URLs.");
            }
            if (trimmed.length() > 500) throw new BadRequestException("INVALID_IMAGE_URL", "Image URL is too long.");
            ProductImage image = new ProductImage();
            image.setUrl(trimmed);
            image.setAltText(product.getName());
            image.setSortOrder(order++);
            product.addImage(image);
        }
    }

    private ProductVariant buildVariant(Product product, VariantRequest request, UUID ignoredId, Set<String> combos, int index) {
        String color = request.color() == null ? "" : request.color().trim();
        String size = request.size() == null ? "" : request.size().trim();
        String comboKey = (color + "|" + size).toLowerCase(Locale.ROOT);
        if (!combos.add(comboKey)) {
            throw new BadRequestException("DUPLICATE_VARIANT", "Each colour and size combination must be unique.");
        }
        ProductVariant variant = new ProductVariant();
        variant.setProduct(product);
        variant.setColor(color);
        variant.setColorHex(request.colorHex());
        variant.setSize(size);
        variant.setPriceOverride(request.priceOverride() == null ? null : Money.scale(request.priceOverride()));
        variant.setActive(request.active() == null || request.active());
        variant.setSku(uniqueSku(product.getSlug(), request.sku(), index, null));
        Inventory inventory = new Inventory();
        inventory.setVariant(variant);
        inventory.setQuantity(request.stock());
        variant.setInventory(inventory);
        return variant;
    }

    private void updateVariant(ProductVariant variant, VariantRequest request, Set<String> combos) {
        String color = request.color() == null ? "" : request.color().trim();
        String size = request.size() == null ? "" : request.size().trim();
        String comboKey = (color + "|" + size).toLowerCase(Locale.ROOT);
        if (!combos.add(comboKey)) {
            throw new BadRequestException("DUPLICATE_VARIANT", "Each colour and size combination must be unique.");
        }
        Inventory inventory = variant.getInventory();
        int reserved = inventory == null ? 0 : inventory.getReservedQuantity();
        if (request.stock() < reserved) {
            throw new ConflictException("STOCK_BELOW_RESERVED",
                    "Stock for " + variant.getSku() + " cannot be lower than the " + reserved + " units reserved by open orders.");
        }
        variant.setColor(color);
        variant.setColorHex(request.colorHex());
        variant.setSize(size);
        variant.setPriceOverride(request.priceOverride() == null ? null : Money.scale(request.priceOverride()));
        if (request.active() != null) variant.setActive(request.active());
        if (request.sku() != null && !request.sku().isBlank() && !request.sku().trim().equalsIgnoreCase(variant.getSku())) {
            variant.setSku(uniqueSku(variant.getProduct().getSlug(), request.sku(), 0, variant.getId()));
        }
        if (inventory == null) {
            inventory = new Inventory();
            inventory.setVariant(variant);
            variant.setInventory(inventory);
        }
        inventory.setQuantity(request.stock());
    }

    private String uniqueSlug(String raw, UUID excludeId) {
        String base = Money.slugify(raw);
        if (base.isBlank()) base = "product";
        if (base.length() > 180) base = base.substring(0, 180);
        String candidate = base;
        int suffix = 2;
        while (true) {
            Optional<Product> existing = productRepository.findBySlugIgnoreCase(candidate);
            if (existing.isEmpty() || (excludeId != null && existing.get().getId().equals(excludeId))) return candidate;
            candidate = base + "-" + suffix++;
        }
    }

    private String uniqueSku(String productSlug, String requested, int index, UUID excludeId) {
        String base = requested != null && !requested.isBlank() ? requested.trim().toUpperCase(Locale.ROOT)
                : (Money.slugify(productSlug == null ? "urbancart" : productSlug).toUpperCase(Locale.ROOT) + "-" + String.format("%03d", index));
        if (base.length() > 70) base = base.substring(0, 70);
        String candidate = base;
        int suffix = 2;
        while (true) {
            Optional<ProductVariant> existing = variantRepository.findBySkuIgnoreCase(candidate);
            if (existing.isEmpty() || (excludeId != null && existing.get().getId().equals(excludeId))) return candidate;
            candidate = base + "-" + suffix++;
        }
    }

    private void validatePricing(ProductRequest request) {
        if (request.compareAtPrice() != null && request.compareAtPrice().compareTo(request.price()) < 0) {
            throw new BadRequestException("INVALID_COMPARE_PRICE", "Compare-at price must be at least the selling price.");
        }
    }

    private Product require(UUID id) {
        return productRepository.findById(id).orElseThrow(() -> new NotFoundException("Product not found."));
    }
}
