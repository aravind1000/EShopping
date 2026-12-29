package com.eshoppingzone.product.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "inventory-service")
public interface InventoryClient {
    @PostMapping("/api/v1/inventory/stock-update")
    StockResult initializeStock(@RequestBody InitialStock request);

    record InitialStock(Long productId, Integer availableStock) { }
    record StockResult(Long productId, Integer availableStock) { }
}
