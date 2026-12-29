package com.eshoppingzone.inventory.service;

import com.eshoppingzone.inventory.client.ProductClient;
import com.eshoppingzone.inventory.enums.UserRole;
import com.eshoppingzone.inventory.exception.ForbiddenException;
import com.eshoppingzone.inventory.exception.ResourceNotFoundException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StockAuthorizationTest {
    private final ProductClient products = mock(ProductClient.class);
    private final StockAuthorization authorization = new StockAuthorization(products);

    @Test
    void merchantCanChangeOnlyOwnedProducts() {
        when(products.getProduct(10L)).thenReturn(new ProductClient.ProductOwner(10L, 50L));
        assertDoesNotThrow(() -> authorization.requireProductOwner(10L, 50L, UserRole.MERCHANT));
        assertThrows(ForbiddenException.class, () -> authorization.requireProductOwner(10L, 99L, UserRole.MERCHANT));
        assertDoesNotThrow(() -> authorization.requireProductOwner(10L, 1L, UserRole.ADMIN));
    }

    @Test
    void missingOrUnownedProductCannotBeInitializedByMerchant() {
        when(products.getProduct(10L)).thenReturn(null);
        assertThrows(ResourceNotFoundException.class, () -> authorization.requireProductOwner(10L, 50L, UserRole.MERCHANT));
        when(products.getProduct(10L)).thenReturn(new ProductClient.ProductOwner(10L, null));
        assertThrows(ForbiddenException.class, () -> authorization.requireProductOwner(10L, 50L, UserRole.MERCHANT));
    }
}
