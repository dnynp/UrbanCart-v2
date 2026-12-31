package com.urbancart.inventory.service;

import com.urbancart.admin.dto.AdminDtos.InventoryItemResponse;
import com.urbancart.common.exception.BadRequestException;
import com.urbancart.common.exception.NotFoundException;
import com.urbancart.config.AppProperties;
import com.urbancart.inventory.entity.Inventory;
import com.urbancart.inventory.repository.InventoryRepository;
import com.urbancart.product.entity.Product;
import com.urbancart.product.entity.ProductVariant;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class InventoryService {
    private final InventoryRepository inventoryRepository;
    private final AppProperties properties;

    @Transactional(readOnly = true)
    public Page<InventoryItemResponse> list(boolean lowStockOnly, int page, int size) {
        int safeSize = Math.min(100, Math.max(1, size));
        List<InventoryItemResponse> all = inventoryRepository.findAll().stream()
                .map(this::toResponse)
                .filter(item -> !lowStockOnly || item.lowStock())
                .sorted(Comparator.comparingInt(InventoryItemResponse::available)
                        .thenComparing(InventoryItemResponse::productName))
                .toList();
        int safePage = Math.max(0, page);
        int from = Math.min(all.size(), safePage * safeSize);
        int to = Math.min(all.size(), from + safeSize);
        return new PageImpl<>(all.subList(from, to), PageRequest.of(safePage, safeSize), all.size());
    }

    @Transactional
    public InventoryItemResponse setStock(UUID variantId, int quantity) {
        Inventory inventory = inventoryRepository.findByVariantIdForUpdate(variantId)
                .orElseThrow(() -> new NotFoundException("Inventory record not found."));
        if (quantity < 0) throw new BadRequestException("INVALID_STOCK", "Stock cannot be negative.");
        if (quantity < inventory.getReservedQuantity()) {
            throw new BadRequestException("STOCK_BELOW_RESERVED",
                    "Stock cannot be below the " + inventory.getReservedQuantity() + " units reserved by open orders.");
        }
        inventory.setQuantity(quantity);
        return toResponse(inventoryRepository.saveAndFlush(inventory));
    }

    private InventoryItemResponse toResponse(Inventory inventory) {
        ProductVariant variant = inventory.getVariant();
        Product product = variant.getProduct();
        int available = inventory.available();
        boolean lowStock = available <= properties.getCommerce().getLowStockThreshold();
        return new InventoryItemResponse(variant.getId(), variant.getSku(), product.getId(), product.getName(),
                variant.getColor(), variant.getSize(), inventory.getQuantity(), inventory.getReservedQuantity(),
                available, inventory.getVersion(), variant.isActive(), product.isActive(), lowStock,
                inventory.getUpdatedAt());
    }
}
