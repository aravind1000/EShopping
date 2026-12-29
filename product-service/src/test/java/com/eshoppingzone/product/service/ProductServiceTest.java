package com.eshoppingzone.product.service;

import com.eshoppingzone.product.dto.ProductCreateRequest;
import com.eshoppingzone.product.dto.ProductDto;
import com.eshoppingzone.product.dto.ProductUpdateRequest;
import com.eshoppingzone.product.dto.CategoryDto;
import com.eshoppingzone.product.client.InventoryClient;
import com.eshoppingzone.product.client.MerchantAccountClient;
import com.eshoppingzone.product.exception.BadRequestException;
import com.eshoppingzone.product.exception.ForbiddenException;
import com.eshoppingzone.product.exception.ConflictException;
import com.eshoppingzone.product.exception.ResourceNotFoundException;
import com.eshoppingzone.product.enums.UserRole;
import com.eshoppingzone.product.security.UserPrincipal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.junit.jupiter.api.AfterEach;
import com.eshoppingzone.product.entity.Category;
import com.eshoppingzone.product.entity.Product;
import com.eshoppingzone.product.repository.CategoryRepository;
import com.eshoppingzone.product.repository.ProductRepository;
import com.eshoppingzone.product.service.impl.ProductServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private MerchantAccountClient merchantAccountClient;

    @Mock
    private InventoryClient inventoryClient;

    private ProductServiceImpl productService;

    @BeforeEach
    void setUp() {
        productService = new ProductServiceImpl(productRepository, categoryRepository, null, merchantAccountClient, inventoryClient);
    }

    @AfterEach
    void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test
    void inactiveProductsArePrivateToTheirMerchantAndAdministrators() {
        Product draft = Product.builder().id(10L).merchantId(50L).name("Private draft").active(false).build();
        when(productRepository.findById(10L)).thenReturn(Optional.of(draft));
        assertThrows(ResourceNotFoundException.class, () -> productService.getProductById(10L));
        authenticate(99L, UserRole.MERCHANT);
        assertThrows(ResourceNotFoundException.class, () -> productService.getProductById(10L));
        authenticate(50L, UserRole.CUSTOMER);
        assertThrows(ResourceNotFoundException.class, () -> productService.getProductById(10L));
        authenticate(50L, UserRole.MERCHANT);
        assertEquals("Private draft", productService.getProductById(10L).getName());
        authenticate(1L, UserRole.ADMIN);
        assertEquals("Private draft", productService.getProductById(10L).getName());
    }

    @Test
    void publishedProductsRemainPublic() {
        when(productRepository.findById(10L)).thenReturn(Optional.of(Product.builder().id(10L).active(true).build()));
        assertEquals(10L, productService.getProductById(10L).getId());
    }

    @Test
    void categoryAssignedToMerchantCannotBeDeletedEvenWithoutProducts() {
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(Category.builder().id(1L).name("Electronics").build()));
        when(merchantAccountClient.getAccountsByRole("MERCHANT"))
                .thenReturn(List.of(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", 1L)));
        assertThrows(ConflictException.class, () -> productService.deleteCategory(1L));
        verify(categoryRepository, never()).delete(any());
    }

    @Test
    void categoryDeletionRequiresSuccessfulAssignmentVerification() {
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(Category.builder().id(1L).name("Electronics").build()));
        when(merchantAccountClient.getAccountsByRole("MERCHANT")).thenThrow(new IllegalStateException("Auth unavailable"));
        assertThrows(BadRequestException.class, () -> productService.deleteCategory(1L));
        verify(categoryRepository, never()).delete(any());
    }

    @Test
    void unassignedEmptyCategoryCanBeDeleted() {
        Category category = Category.builder().id(1L).name("Electronics").build();
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(merchantAccountClient.getAccountsByRole("MERCHANT")).thenReturn(List.of());
        productService.deleteCategory(1L);
        verify(categoryRepository).delete(category);
    }

    @Test
    void categoryDuplicateCheckUsesTheNormalizedName() {
        when(categoryRepository.existsByNameIgnoreCase("Electronics")).thenReturn(true);
        assertThrows(ConflictException.class, () -> productService.createCategory(
                CategoryDto.builder().name("  Electronics  ").build()));
        verify(categoryRepository, never()).save(any());
    }

    private void authenticate(Long id, UserRole role) {
        UserPrincipal user = UserPrincipal.builder().userId(id).role(role).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
    }

    @Test
    @DisplayName("Create product listing successfully by merchant")
    void createProduct_Success() {
        Category category = Category.builder().id(1L).name("Electronics").build();

        ProductCreateRequest request = ProductCreateRequest.builder()
                .name("Wireless Noise-Canceling Headphones")
                .description("High-end bluetooth headphones")
                .price(new BigDecimal("199.99"))
                .categoryId(1L)
                .imageUrl("https://example.com/headphones.jpg")
                .specifications(new HashMap<>())
                .build();

        when(categoryRepository.findById(1L)).thenReturn(Optional.of(category));
        when(merchantAccountClient.getCurrentAccount()).thenReturn(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", 1L));
        when(inventoryClient.initializeStock(any())).thenReturn(new InventoryClient.StockResult(10L, 0));

        Product savedProduct = Product.builder()
                .id(10L)
                .merchantId(50L)
                .category(category)
                .name(request.getName())
                .description(request.getDescription())
                .price(request.getPrice())
                .imageUrl(request.getImageUrl())
                .active(true)
                .build();

        when(productRepository.saveAndFlush(any(Product.class))).thenReturn(savedProduct);

        ProductDto result = productService.createProduct(50L, request);

        assertNotNull(result);
        assertEquals(10L, result.getId());
        assertEquals("Wireless Noise-Canceling Headphones", result.getName());
        assertEquals(new BigDecimal("199.99"), result.getPrice());
        assertEquals(50L, result.getMerchantId());
        verify(inventoryClient).initializeStock(new InventoryClient.InitialStock(10L, 0));
    }

    @Test
    @DisplayName("Update own product successfully by merchant")
    void updateProduct_OwnProduct_Success() {
        Category category = Category.builder().id(1L).name("Electronics").build();

        Product product = Product.builder()
                .id(10L)
                .merchantId(50L)
                .category(category)
                .name("Old Product Name")
                .description("Old Description")
                .price(new BigDecimal("100.00"))
                .active(true)
                .build();

        ProductUpdateRequest request = ProductUpdateRequest.builder()
                .name("New Product Name")
                .price(new BigDecimal("120.00"))
                .build();

        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class))).thenReturn(product);

        ProductDto result = productService.updateProduct(50L, 10L, request, false);

        assertNotNull(result);
        assertEquals("New Product Name", product.getName());
        assertEquals(new BigDecimal("120.00"), product.getPrice());
    }

    @Test
    @DisplayName("Update product of another merchant throws ForbiddenException")
    void updateProduct_OtherMerchant_ThrowsForbidden() {
        Category category = Category.builder().id(1L).name("Electronics").build();

        Product product = Product.builder()
                .id(10L)
                .merchantId(50L) // Owned by merchant 50
                .category(category)
                .name("Product Name")
                .price(new BigDecimal("100.00"))
                .active(true)
                .build();

        ProductUpdateRequest request = ProductUpdateRequest.builder()
                .name("Malicious Edit")
                .build();

        when(productRepository.findById(10L)).thenReturn(Optional.of(product));

        // Merchant 99 attempts to update merchant 50's product
        assertThrows(ForbiddenException.class, () ->
                productService.updateProduct(99L, 10L, request, false)
        );

        verify(productRepository, never()).save(any());
    }

    @Test
    @DisplayName("Admin can update any product regardless of merchantId")
    void updateProduct_ByAdmin_Success() {
        Category category = Category.builder().id(1L).name("Electronics").build();

        Product product = Product.builder()
                .id(10L)
                .merchantId(50L)
                .category(category)
                .name("Product Name")
                .price(new BigDecimal("100.00"))
                .active(true)
                .build();

        ProductUpdateRequest request = ProductUpdateRequest.builder()
                .name("Admin Modifies Name")
                .build();

        when(productRepository.findById(10L)).thenReturn(Optional.of(product));
        when(productRepository.save(any(Product.class))).thenReturn(product);

        ProductDto result = productService.updateProduct(1L, 10L, request, true); // isAdmin = true

        assertNotNull(result);
        assertEquals("Admin Modifies Name", product.getName());
    }

    @Test
    @DisplayName("Search active products returns matching page")
    void searchProducts_Success() {
        Category category = Category.builder().id(1L).name("Electronics").build();

        Product product = Product.builder()
                .id(10L)
                .merchantId(50L)
                .category(category)
                .name("Apple iPhone 15")
                .description("Latest smartphone")
                .price(new BigDecimal("999.99"))
                .active(true)
                .build();

        Pageable pageable = PageRequest.of(0, 10);
        when(productRepository.searchProducts("iphone", pageable))
                .thenReturn(new PageImpl<>(List.of(product)));

        Page<ProductDto> result = productService.searchProducts("iphone", pageable);

        assertNotNull(result);
        assertEquals(1, result.getTotalElements());
        assertEquals("Apple iPhone 15", result.getContent().get(0).getName());
    }

    @Test
    void createProduct_PreservesInactiveStatusAndInitialStock() {
        when(merchantAccountClient.getCurrentAccount()).thenReturn(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", 1L));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(Category.builder().id(1L).name("Electronics").build()));
        when(productRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            Product product = invocation.getArgument(0);
            product.setId(10L);
            return product;
        });
        when(inventoryClient.initializeStock(any())).thenReturn(new InventoryClient.StockResult(10L, 7));
        ProductDto product = productService.createProduct(50L, ProductCreateRequest.builder()
                .name("Draft product").description("Details").price(BigDecimal.TEN).categoryId(1L).active(false).initialStock(7).build());

        assertFalse(product.getActive());
        verify(inventoryClient).initializeStock(new InventoryClient.InitialStock(10L, 7));
    }

    @Test
    void createProduct_RejectsUnassignedCategoryBeforeWriting() {
        when(merchantAccountClient.getCurrentAccount()).thenReturn(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", 2L));
        assertThrows(ForbiddenException.class, () -> productService.createProduct(50L,
                ProductCreateRequest.builder().categoryId(1L).build()));
        verifyNoInteractions(productRepository, inventoryClient);
    }

    @Test
    void createProduct_CompensatesOnlyNewProductWhenInventoryUnavailable() {
        when(merchantAccountClient.getCurrentAccount()).thenReturn(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", 1L));
        when(categoryRepository.findById(1L)).thenReturn(Optional.of(Category.builder().id(1L).name("Electronics").build()));
        when(productRepository.saveAndFlush(any())).thenReturn(Product.builder().id(10L).build());
        when(inventoryClient.initializeStock(any())).thenThrow(new IllegalStateException("Inventory unavailable"));

        assertThrows(BadRequestException.class, () -> productService.createProduct(50L,
                ProductCreateRequest.builder().categoryId(1L).initialStock(5).build()));
        verify(productRepository).deleteById(10L);
    }

    @Test
    void merchantCatalogueIncludesOwnInactiveProductsAndPassesSearch() {
        Pageable pageable = PageRequest.of(0, 10);
        Product inactive = Product.builder().id(10L).merchantId(50L).active(false).name("Draft").build();
        when(productRepository.findMerchantProducts(50L, "Draft", pageable)).thenReturn(new PageImpl<>(List.of(inactive), pageable, 1));

        Page<ProductDto> result = productService.getMerchantProducts(50L, " Draft ", pageable);

        assertEquals(1, result.getTotalElements());
        assertFalse(result.getContent().get(0).getActive());
        assertEquals(50L, result.getContent().get(0).getMerchantId());
    }
}
