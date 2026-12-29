package com.eshoppingzone.inventory.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "product-service")
public interface ProductClient {
    @GetMapping("/api/v1/products/{id}")
    ProductOwner getProduct(@PathVariable("id") Long id);

    record ProductOwner(Long id, Long merchantId) { }
}
