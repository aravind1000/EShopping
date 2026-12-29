package com.eshoppingzone.inventory.service;

import com.eshoppingzone.inventory.client.ProductClient;
import com.eshoppingzone.inventory.enums.UserRole;
import com.eshoppingzone.inventory.exception.ForbiddenException;
import com.eshoppingzone.inventory.exception.ResourceNotFoundException;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StockAuthorization {
    private final ProductClient productClient;

    public void requireProductOwner(Long productId, Long userId, UserRole role) {
        ProductClient.ProductOwner product;
        try {
            product = productClient.getProduct(productId);
        } catch (FeignException.NotFound ex) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        }
        if (product == null || !productId.equals(product.id())) {
            throw new ResourceNotFoundException("Product not found with id: " + productId);
        }
        if (role != UserRole.ADMIN && (role != UserRole.MERCHANT || !userId.equals(product.merchantId()))) {
            throw new ForbiddenException("You do not have permission to update stock for this product");
        }
    }
}
