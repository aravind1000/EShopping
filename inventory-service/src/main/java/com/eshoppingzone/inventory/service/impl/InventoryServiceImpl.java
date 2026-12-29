package com.eshoppingzone.inventory.service.impl;

import com.eshoppingzone.inventory.dto.*;
import com.eshoppingzone.inventory.exception.BadRequestException;
import com.eshoppingzone.inventory.exception.ResourceNotFoundException;
import com.eshoppingzone.inventory.entity.Inventory;
import com.eshoppingzone.inventory.entity.InventoryHistory;
import com.eshoppingzone.inventory.event.InventoryEventPublisher;
import com.eshoppingzone.inventory.repository.InventoryHistoryRepository;
import com.eshoppingzone.inventory.repository.InventoryRepository;
import com.eshoppingzone.inventory.service.InventoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
@Transactional
public class InventoryServiceImpl implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryServiceImpl.class);

    private final InventoryRepository inventoryRepository;
    private final InventoryHistoryRepository historyRepository;
    private final InventoryEventPublisher eventPublisher;

    public InventoryServiceImpl(InventoryRepository inventoryRepository,
                                InventoryHistoryRepository historyRepository,
                                InventoryEventPublisher eventPublisher) {
        this.inventoryRepository = inventoryRepository;
        this.historyRepository = historyRepository;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public InventoryDto getInventory(Long productId) {
        Inventory inventory = inventoryRepository.findByProductId(productId)
                .orElseGet(() -> Inventory.builder()
                            .productId(productId)
                            .availableStock(0)
                            .reservedStock(0)
                            .soldStock(0)
                            .lowStockThreshold(5)
                            .build());
        return mapToDto(inventory);
    }

    @Override
    public StockReservationResponse reserveStock(StockReservationRequest request) {
        log.info("Attempting to reserve stock for orderId: {} with {} items", request.getOrderId(), request.getItems().size());
        List<StockReservationResponse.ReservedItemDetail> details = new ArrayList<>();
        var quantities = new java.util.TreeMap<Long, Integer>();
        for (var item : request.getItems()) {
            if (item == null || item.getProductId() == null || item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BadRequestException("Reservation items require a product and positive quantity");
            }
            try { quantities.merge(item.getProductId(), item.getQuantity(), Math::addExact); }
            catch (ArithmeticException ex) { throw new BadRequestException("Reservation quantity is too large"); }
        }
        var movements = new java.util.HashMap<Long, Integer>();

        // Lock products consistently and account for this order before changing any stock.
        for (var entry : quantities.entrySet()) {
            Long productId = entry.getKey();
            int quantity = entry.getValue();
            Inventory inv = inventoryRepository.findByProductIdForUpdate(productId).orElse(null);
            var history = historyRepository.findByOrderId(request.getOrderId()).stream()
                    .filter(h -> productId.equals(h.getProductId())).toList();
            int alreadyReserved = movementQuantity(history, "RESERVE");
            if (movementQuantity(history, "RELEASE") > 0 || movementQuantity(history, "RETURN") > 0) {
                throw new BadRequestException("Stock for this order has already been released");
            }
            if (alreadyReserved != 0 && alreadyReserved != quantity) {
                throw new BadRequestException("A reservation retry must contain the original order quantities");
            }
            int needed = alreadyReserved == quantity ? 0 : quantity;
            movements.put(productId, needed);

            if (inv == null || inv.getAvailableStock() < needed) {
                int available = inv != null ? inv.getAvailableStock() : 0;
                log.warn("Insufficient stock for productId: {}. Requested: {}, Available: {}",
                        productId, quantity, available);

                details.add(StockReservationResponse.ReservedItemDetail.builder()
                        .productId(productId)
                        .requestedQuantity(quantity)
                        .reservedQuantity(0)
                        .available(false)
                        .build());

                return StockReservationResponse.builder()
                        .successful(false)
                        .orderId(request.getOrderId())
                        .message("Insufficient stock for product id: " + productId)
                        .reservedItems(details)
                        .build();
            }

            details.add(StockReservationResponse.ReservedItemDetail.builder()
                    .productId(productId)
                    .requestedQuantity(quantity)
                    .reservedQuantity(quantity)
                    .available(true)
                    .build());
        }

        // 2. Reservation phase: atomically decrement available and increment reserved
        for (var entry : quantities.entrySet()) {
            Long productId = entry.getKey();
            int quantity = movements.get(productId);
            if (quantity == 0) continue;
            int updated = inventoryRepository.atomicReserveStock(productId, quantity);
            if (updated == 0) {
                throw new BadRequestException("Stock reservation failed due to concurrent update for product: " + productId);
            }

            Inventory current = inventoryRepository.findByProductId(productId).orElseThrow();
            historyRepository.save(InventoryHistory.builder()
                    .productId(productId)
                    .orderId(request.getOrderId())
                    .changeType("RESERVE")
                    .quantity(quantity)
                    .availableStockAfter(current.getAvailableStock())
                    .reservedStockAfter(current.getReservedStock())
                    .build());
        }

        log.info("Successfully reserved stock for orderId: {}", request.getOrderId());
        return StockReservationResponse.builder()
                .successful(true)
                .orderId(request.getOrderId())
                .message("Stock reserved successfully")
                .reservedItems(details)
                .build();
    }

    @Override
    public void releaseStock(StockReleaseRequest request) {
        log.info("Restoring stock for orderId: {}", request.getOrderId());
        if (request.getItems() == null || request.getItems().isEmpty()) {
            return;
        }

        for (StockReservationRequest.StockItemRequest item : request.getItems()) {
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BadRequestException("Stock quantity must be positive");
            }
            // Serialize retries before reading this order's movements. Aggregate product
            // counters alone cannot tell which order owns reserved or sold units.
            if (inventoryRepository.findByProductIdForUpdate(item.getProductId()).isEmpty()) {
                continue;
            }
            List<InventoryHistory> history = historyRepository.findByOrderId(request.getOrderId()).stream()
                    .filter(entry -> item.getProductId().equals(entry.getProductId()))
                    .toList();
            int reserved = movementQuantity(history, "RESERVE");
            int confirmed = movementQuantity(history, "CONFIRM");
            int released = movementQuantity(history, "RELEASE");
            int returned = movementQuantity(history, "RETURN");
            int releaseQuantity = Math.min(item.getQuantity(), Math.max(0, reserved - confirmed - released));
            int returnQuantity = Math.min(item.getQuantity() - releaseQuantity, Math.max(0, confirmed - returned));
            if (releaseQuantity > 0) {
                if (inventoryRepository.atomicReleaseStock(item.getProductId(), releaseQuantity) == 0) {
                    throw new BadRequestException("Could not release reserved stock for product: " + item.getProductId());
                }
                recordRestoration(request.getOrderId(), item.getProductId(), releaseQuantity, "RELEASE");
            }
            if (returnQuantity > 0) {
                if (inventoryRepository.atomicReturnSoldStock(item.getProductId(), returnQuantity) == 0) {
                    throw new BadRequestException("Could not restore sold stock for product: " + item.getProductId());
                }
                recordRestoration(request.getOrderId(), item.getProductId(), returnQuantity, "RETURN");
            }
        }
    }

    private int movementQuantity(List<InventoryHistory> history, String type) {
        return history.stream().filter(entry -> type.equals(entry.getChangeType()))
                .mapToInt(InventoryHistory::getQuantity).sum();
    }

    private void recordRestoration(Long orderId, Long productId, int quantity, String type) {
        Inventory current = inventoryRepository.findByProductId(productId).orElseThrow();
        historyRepository.save(InventoryHistory.builder()
                .productId(productId).orderId(orderId).changeType(type).quantity(quantity)
                .availableStockAfter(current.getAvailableStock())
                .reservedStockAfter(current.getReservedStock()).build());
    }

    @Override
    public void confirmStock(StockConfirmRequest request) {
        log.info("Confirming reserved stock as sold for orderId: {}", request.getOrderId());
        if (request.getItems() == null || request.getItems().isEmpty()) {
            return;
        }

        for (StockReservationRequest.StockItemRequest item : request.getItems()) {
            if (item.getQuantity() == null || item.getQuantity() <= 0) {
                throw new BadRequestException("Stock quantity must be positive");
            }
            if (inventoryRepository.findByProductIdForUpdate(item.getProductId()).isEmpty()) {
                throw new BadRequestException("Inventory not found for product: " + item.getProductId());
            }
            List<InventoryHistory> history = historyRepository.findByOrderId(request.getOrderId()).stream()
                    .filter(entry -> item.getProductId().equals(entry.getProductId())).toList();
            int reserved = movementQuantity(history, "RESERVE");
            int confirmed = movementQuantity(history, "CONFIRM");
            int released = movementQuantity(history, "RELEASE");
            int remaining = Math.max(0, reserved - confirmed - released);
            int quantity = Math.min(item.getQuantity(), remaining);
            // A retried confirmation cannot consume another order's reserved units.
            if (quantity == 0) continue;
            int updated = inventoryRepository.atomicConfirmStock(item.getProductId(), quantity);
            if (updated == 0) throw new BadRequestException("Could not confirm reserved stock for product: " + item.getProductId());
            if (updated > 0) {
                Inventory current = inventoryRepository.findByProductId(item.getProductId()).orElseThrow();
                historyRepository.save(InventoryHistory.builder()
                        .productId(item.getProductId())
                        .orderId(request.getOrderId())
                        .changeType("CONFIRM")
                        .quantity(quantity)
                        .availableStockAfter(current.getAvailableStock())
                        .reservedStockAfter(current.getReservedStock())
                        .build());
                log.info("Confirmed {} units sold for productId: {}", quantity, item.getProductId());

                if (current.getAvailableStock() <= current.getLowStockThreshold()) {
                    eventPublisher.publishLowStock(current.getProductId(), current.getAvailableStock(), current.getLowStockThreshold());
                }
            }
        }
    }

    @Override
    public InventoryDto updateStock(StockUpdateRequest request) {
        Inventory inventory = inventoryRepository.findByProductIdForUpdate(request.getProductId())
                .orElseGet(() -> Inventory.builder()
                        .productId(request.getProductId())
                        .availableStock(0)
                        .reservedStock(0)
                        .soldStock(0)
                        .lowStockThreshold(5)
                        .build());

        inventory.setAvailableStock(request.getAvailableStock());
        if (request.getLowStockThreshold() != null) {
            inventory.setLowStockThreshold(request.getLowStockThreshold());
        }

        Inventory saved = inventoryRepository.save(inventory);

        historyRepository.save(InventoryHistory.builder()
                .productId(request.getProductId())
                .changeType("MANUAL_UPDATE")
                .quantity(request.getAvailableStock())
                .availableStockAfter(saved.getAvailableStock())
                .reservedStockAfter(saved.getReservedStock())
                .build());

        log.info("Updated inventory for productId: {}, new available: {}", request.getProductId(), saved.getAvailableStock());
        return mapToDto(saved);
    }

    private InventoryDto mapToDto(Inventory inventory) {
        long total = (long) inventory.getAvailableStock() + inventory.getReservedStock() + inventory.getSoldStock();
        return InventoryDto.builder()
                .id(inventory.getId())
                .productId(inventory.getProductId())
                .availableStock(inventory.getAvailableStock())
                .reservedStock(inventory.getReservedStock())
                .soldStock(inventory.getSoldStock())
                .totalStock(total)
                .lowStockThreshold(inventory.getLowStockThreshold())
                .version(inventory.getVersion())
                .updatedAt(inventory.getUpdatedAt())
                .build();
    }
}
