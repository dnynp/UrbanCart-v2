package com.urbancart.cart.service;

import com.urbancart.cart.dto.CartDtos.*;
import com.urbancart.cart.entity.Cart;
import com.urbancart.cart.entity.CartItem;
import com.urbancart.cart.repository.CartItemRepository;
import com.urbancart.cart.repository.CartRepository;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.common.service.PricingService;
import com.urbancart.common.service.PricingService.PriceBreakdown;
import com.urbancart.common.util.Money;
import com.urbancart.config.AppProperties;
import com.urbancart.coupon.dto.CouponDtos.CouponValidation;
import com.urbancart.coupon.service.CouponService;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.product.repository.ProductVariantRepository;
import com.urbancart.product.service.ProductMapper;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CartService {
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final ProductVariantRepository variantRepository;
    private final InventoryRepository inventoryRepository;
    private final UserRepository userRepository;
    private final PricingService pricingService;
    private final CouponService couponService;
    private final ProductMapper productMapper;
    private final AppProperties properties;

    @Transactional
    public CartResponse getCart(UUID userId, String shippingMethod) {
        Cart cart = getOrCreateCart(userId);
        return toResponse(cart, shippingMethod);
    }

    @Transactional
    public CartResponse addItem(UUID userId, AddToCartRequest request) {
        Cart cart = lockOrCreateCart(userId);
        ProductVariant variant = variantRepository.findById(request.variantId())
                .orElseThrow(() -> new NotFoundException("Product variant not found."));
        ensurePurchasable(variant);
        int requested = request.quantity() == null ? 1 : request.quantity();
        Inventory inventory = inventoryRepository.findByVariantId(variant.getId())
                .orElseThrow(() -> new ConflictException("OUT_OF_STOCK", "This item is currently unavailable."));
        int cap = lineCap(variant, inventory);
        if (requested > cap) {
            throw new ConflictException("INSUFFICIENT_STOCK", "Only " + cap + " of this item can be added to your bag.");
        }
        CartItem existing = cartItemRepository.findByCartIdAndVariantId(cart.getId(), variant.getId()).orElse(null);
        if (existing != null) {
            int next = existing.getQuantity() + requested;
            if (next > cap) {
                throw new ConflictException("INSUFFICIENT_STOCK",
                        "You can add up to " + cap + " of this item per order.");
            }
            existing.setQuantity(next);
            cartItemRepository.save(existing);
        } else {
            cartItemRepository.save(new CartItem(cart, variant, requested));
        }
        cartRepository.save(cart);
        return toResponse(getOrCreateCart(userId), null);
    }

    @Transactional
    public CartResponse updateItem(UUID userId, UUID itemId, UpdateCartItemRequest request) {
        Cart cart = lockOrCreateCart(userId);
        CartItem item = cartItemRepository.findByIdAndCartUserId(itemId, userId)
                .orElseThrow(() -> new NotFoundException("Cart item not found."));
        ProductVariant variant = item.getVariant();
        ensurePurchasable(variant);
        Inventory inventory = inventoryRepository.findByVariantId(variant.getId())
                .orElseThrow(() -> new ConflictException("OUT_OF_STOCK", "This item is currently unavailable."));
        int cap = lineCap(variant, inventory);
        if (request.quantity() > cap) {
            throw new ConflictException("INSUFFICIENT_STOCK", "Only " + cap + " of this item are available.");
        }
        item.setQuantity(request.quantity());
        cartItemRepository.save(item);
        cartRepository.save(cart);
        return toResponse(cart, null);
    }

    @Transactional
    public CartResponse removeItem(UUID userId, UUID itemId) {
        Cart cart = lockOrCreateCart(userId);
        CartItem item = cartItemRepository.findByIdAndCartUserId(itemId, userId)
                .orElseThrow(() -> new NotFoundException("Cart item not found."));
        cartItemRepository.delete(item);
        cartItemRepository.flush();
        cart.getItems().removeIf(entry -> entry.getId().equals(itemId));
        cartRepository.save(cart);
        return toResponse(getOrCreateCart(userId), null);
    }

    @Transactional
    public CartResponse clear(UUID userId) {
        Cart cart = lockOrCreateCart(userId);
        cartItemRepository.deleteAllByCartId(cart.getId());
        cart.setCouponCode(null);
        cartRepository.save(cart);
        return toResponse(getOrCreateCart(userId), null);
    }

    @Transactional
    public CartResponse applyCoupon(UUID userId, String rawCode) {
        Cart cart = lockOrCreateCart(userId);
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        BigDecimal subtotal = subtotalOf(items);
        CouponValidation validation = couponService.validate(rawCode, subtotal);
        if (!validation.valid()) {
            throw new BadRequestException("COUPON_INVALID", validation.message());
        }
        cart.setCouponCode(validation.coupon().code());
        cartRepository.save(cart);
        return toResponse(cart, null);
    }

    @Transactional
    public CartResponse removeCoupon(UUID userId) {
        Cart cart = lockOrCreateCart(userId);
        cart.setCouponCode(null);
        cartRepository.save(cart);
        return toResponse(cart, null);
    }

    /**
     * Merges an anonymous browser bag after sign-in. Quantities are clamped to
     * available stock and the per-line cap; unavailable items are skipped.
     */
    @Transactional
    public CartResponse merge(UUID userId, MergeCartRequest request) {
        Cart cart = lockOrCreateCart(userId);
        int added = 0;
        if (request.items() != null) {
            for (MergeCartItem incoming : request.items()) {
                ProductVariant variant = variantRepository.findById(incoming.variantId()).orElse(null);
                if (variant == null || !variant.isActive() || !variant.getProduct().isActive()) continue;
                Inventory inventory = inventoryRepository.findByVariantId(variant.getId()).orElse(null);
                if (inventory == null) continue;
                int cap = lineCap(variant, inventory);
                if (cap <= 0) continue;
                CartItem existing = cartItemRepository.findByCartIdAndVariantId(cart.getId(), variant.getId()).orElse(null);
                int current = existing == null ? 0 : existing.getQuantity();
                int next = Math.min(cap, current + Math.max(1, incoming.quantity() == null ? 1 : incoming.quantity()));
                if (next <= current) continue;
                if (existing != null) {
                    existing.setQuantity(next);
                    cartItemRepository.save(existing);
                } else {
                    cartItemRepository.save(new CartItem(cart, variant, next));
                }
                added++;
            }
        }
        cartRepository.save(cart);
        CartResponse response = toResponse(getOrCreateCart(userId), null);
        return new CartResponse(response.items(), response.couponCode(), response.couponMessage(), response.itemCount(),
                response.subtotal(), response.discount(), response.shipping(), response.tax(), response.total(),
                response.shippingMethod(), response.freeShippingRemaining(), response.freeShippingProgress());
    }

    /** Used by checkout inside its own transaction. */
    public Cart requireCart(UUID userId) {
        return cartRepository.findByUserId(userId)
                .orElseThrow(() -> new BadRequestException("CART_EMPTY", "Your bag is empty."));
    }

    @Transactional(readOnly = true)
    public List<CartItemResponse> lineItems(Cart cart) {
        return cartItemRepository.findByCartId(cart.getId()).stream().map(this::toItem).toList();
    }

    private CartResponse toResponse(Cart cart, String shippingMethod) {
        List<CartItem> items = cartItemRepository.findByCartId(cart.getId());
        List<CartItemResponse> lines = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        int count = 0;
        for (CartItem item : items) {
            CartItemResponse line = toItem(item);
            lines.add(line);
            subtotal = Money.add(subtotal, line.lineTotal());
            count += line.quantity();
        }
        PriceBreakdown pricing = pricingService.calculate(subtotal, cart.getCouponCode(), shippingMethod);
        String couponMessage = null;
        if (cart.getCouponCode() != null && !cart.getCouponCode().isBlank()) {
            couponMessage = pricing.couponCode() == null
                    ? "Coupon " + cart.getCouponCode() + " is no longer available for this bag."
                    : pricing.couponMessage();
        }
        BigDecimal threshold = properties.getCommerce().getFreeShippingThreshold();
        BigDecimal remaining = Money.scale(threshold.subtract(pricing.discountedSubtotal()).max(BigDecimal.ZERO));
        int progress = threshold.signum() <= 0 ? 100
                : Math.min(100, pricing.discountedSubtotal().multiply(BigDecimal.valueOf(100))
                .divide(threshold, 0, java.math.RoundingMode.DOWN).intValue());
        return new CartResponse(lines, pricing.couponCode(), couponMessage, count, pricing.subtotal(),
                pricing.discount(), pricing.shipping(), pricing.tax(), pricing.total(), pricing.shippingMethod(),
                remaining, progress);
    }

    private CartItemResponse toItem(CartItem item) {
        ProductVariant variant = item.getVariant();
        Product product = variant.getProduct();
        Inventory inventory = variant.getInventory();
        int available = inventory == null ? 0 : inventory.available();
        BigDecimal unitPrice = variant.effectivePrice(product.getPrice());
        BigDecimal lineTotal = Money.multiply(unitPrice, item.getQuantity());
        String image = product.getImages().isEmpty() ? null : product.getImages().get(0).getUrl();
        int maxQuantity = Math.min(properties.getCommerce().getMaxLineQuantity(), available);
        return new CartItemResponse(item.getId(), variant.getId(), product.getId(), product.getSlug(), product.getName(),
                image, variant.getColor(), variant.getSize(), unitPrice, product.getCompareAtPrice(), item.getQuantity(),
                lineTotal, maxQuantity, available, available > 0 && product.isActive() && variant.isActive(),
                productMapper.toSummary(product));
    }

    private int lineCap(ProductVariant variant, Inventory inventory) {
        return Math.min(properties.getCommerce().getMaxLineQuantity(), inventory.available());
    }

    private void ensurePurchasable(ProductVariant variant) {
        if (!variant.isActive() || !variant.getProduct().isActive()) {
            throw new ConflictException("UNAVAILABLE", "This item is no longer available.");
        }
        Inventory inventory = inventoryRepository.findByVariantId(variant.getId()).orElse(null);
        if (inventory == null || inventory.available() <= 0) {
            throw new ConflictException("OUT_OF_STOCK", "This item is currently sold out.");
        }
    }

    private BigDecimal subtotalOf(List<CartItem> items) {
        return items.stream()
                .map(item -> Money.multiply(item.getVariant().effectivePrice(item.getVariant().getProduct().getPrice()), item.getQuantity()))
                .reduce(BigDecimal.ZERO, Money::add);
    }

    private Cart getOrCreateCart(UUID userId) {
        return cartRepository.findByUserId(userId).orElseGet(() -> {
            User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
            return cartRepository.save(new Cart(user));
        });
    }

    private Cart lockOrCreateCart(UUID userId) {
        Cart existing = cartRepository.findByUserIdForUpdate(userId).orElse(null);
        if (existing != null) return existing;
        User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
        Cart created = cartRepository.saveAndFlush(new Cart(user));
        return cartRepository.findByUserIdForUpdate(userId).orElse(created);
    }
}
