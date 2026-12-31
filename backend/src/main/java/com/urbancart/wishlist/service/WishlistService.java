package com.urbancart.wishlist.service;

import com.urbancart.cart.dto.CartDtos.AddToCartRequest;
import com.urbancart.cart.dto.CartDtos.CartResponse;
import com.urbancart.cart.service.CartService;
import com.urbancart.common.exception.ConflictException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import com.urbancart.product.repository.ProductRepository;
import com.urbancart.product.service.ProductMapper;
import com.urbancart.user.entity.User;
import com.urbancart.user.repository.UserRepository;
import com.urbancart.wishlist.dto.WishlistDtos.*;
import com.urbancart.wishlist.entity.Wishlist;
import com.urbancart.wishlist.entity.WishlistItem;
import com.urbancart.wishlist.repository.WishlistItemRepository;
import com.urbancart.wishlist.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WishlistService {
    private final WishlistRepository wishlistRepository;
    private final WishlistItemRepository wishlistItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final ProductMapper productMapper;
    private final CartService cartService;

    @Transactional
    public WishlistResponse get(UUID userId) {
        Wishlist wishlist = getOrCreate(userId);
        List<WishlistItemResponse> items = wishlistItemRepository.findByWishlistIdOrderByCreatedAtDesc(wishlist.getId())
                .stream()
                .filter(item -> item.getProduct().isActive())
                .map(item -> new WishlistItemResponse(item.getId(), productMapper.toSummary(item.getProduct()), item.getCreatedAt()))
                .toList();
        return new WishlistResponse(items, items.size());
    }

    @Transactional
    public WishlistResponse add(UUID userId, UUID productId) {
        Wishlist wishlist = getOrCreate(userId);
        Product product = productRepository.findByIdAndActiveTrue(productId)
                .orElseThrow(() -> new NotFoundException("Product not found."));
        if (!wishlistItemRepository.existsByWishlistIdAndProductId(wishlist.getId(), productId)) {
            wishlistItemRepository.save(new WishlistItem(wishlist, product));
        }
        return get(userId);
    }

    @Transactional
    public WishlistResponse remove(UUID userId, UUID productId) {
        Wishlist wishlist = getOrCreate(userId);
        wishlistItemRepository.deleteByWishlistIdAndProductId(wishlist.getId(), productId);
        return get(userId);
    }

    @Transactional
    public CartResponse moveToCart(UUID userId, UUID productId, MoveToCartRequest request) {
        Wishlist wishlist = getOrCreate(userId);
        WishlistItem item = wishlistItemRepository.findByWishlistIdAndProductId(wishlist.getId(), productId)
                .orElseThrow(() -> new NotFoundException("Product is not in your wishlist."));
        Product product = item.getProduct();
        if (!product.isActive()) {
            throw new ConflictException("UNAVAILABLE", "This product is no longer available.");
        }
        ProductVariant chosen = null;
        UUID requestedVariant = request == null ? null : request.variantId();
        for (ProductVariant variant : product.getVariants()) {
            if (!variant.isActive() || variant.getInventory() == null || variant.getInventory().available() <= 0) continue;
            if (requestedVariant != null && variant.getId().equals(requestedVariant)) {
                chosen = variant;
                break;
            }
            if (requestedVariant == null && chosen == null) {
                chosen = variant;
            }
        }
        if (chosen == null) {
            throw new ConflictException("OUT_OF_STOCK", "This product is currently sold out.");
        }
        int quantity = request == null || request.quantity() == null ? 1 : request.quantity();
        CartResponse cart = cartService.addItem(userId, new AddToCartRequest(chosen.getId(), quantity));
        wishlistItemRepository.delete(item);
        return cart;
    }

    private Wishlist getOrCreate(UUID userId) {
        return wishlistRepository.findByUserId(userId).orElseGet(() -> {
            User user = userRepository.findById(userId).orElseThrow(() -> new NotFoundException("User not found."));
            return wishlistRepository.save(new Wishlist(user));
        });
    }
}
