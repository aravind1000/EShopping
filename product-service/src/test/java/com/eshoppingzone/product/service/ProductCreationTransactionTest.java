package com.eshoppingzone.product.service;

import com.eshoppingzone.product.client.InventoryClient;
import com.eshoppingzone.product.client.MerchantAccountClient;
import com.eshoppingzone.product.dto.ProductCreateRequest;
import com.eshoppingzone.product.entity.Category;
import com.eshoppingzone.product.entity.Product;
import com.eshoppingzone.product.exception.BadRequestException;
import com.eshoppingzone.product.repository.CategoryRepository;
import com.eshoppingzone.product.repository.ProductRepository;
import com.eshoppingzone.product.service.impl.ProductServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.data.domain.PageRequest;

import javax.sql.DataSource;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = {
        "spring.cloud.config.enabled=false", "spring.config.import=", "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"
})
@Import(ProductServiceImpl.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ProductCreationTransactionTest {
    @Autowired ProductService productService;
    @Autowired ProductRepository products;
    @Autowired CategoryRepository categories;
    @Autowired DataSource dataSource;
    @MockBean MerchantAccountClient accounts;
    @MockBean InventoryClient inventory;
    @MockBean RabbitTemplate rabbitTemplate;
    private Long categoryId;

    @BeforeEach
    void prepareCategory() {
        categoryId = categories.saveAndFlush(Category.builder().name("Transaction catalogue").build()).getId();
        when(accounts.getCurrentAccount()).thenReturn(new MerchantAccountClient.MerchantAccount(50L, "MERCHANT", categoryId));
    }

    @AfterEach
    void clearDisposableDatabase() {
        products.deleteAll();
        categories.deleteAll();
    }

    @Test
    void productIsCommittedAndVisibleToIndependentInventoryOwnerLookup() {
        when(inventory.initializeStock(any())).thenAnswer(invocation -> {
            InventoryClient.InitialStock stock = invocation.getArgument(0);
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            try (var connection = dataSource.getConnection();
                 var statement = connection.prepareStatement("SELECT merchant_id FROM products WHERE id = ?")) {
                statement.setLong(1, stock.productId());
                try (var result = statement.executeQuery()) {
                    assertTrue(result.next(), "Stock owner lookup must see the committed product");
                    assertEquals(50L, result.getLong(1));
                }
            }
            return new InventoryClient.StockResult(stock.productId(), stock.availableStock());
        });

        var created = productService.createProduct(50L, request());

        assertTrue(products.existsById(created.getId()));
        assertFalse(created.getActive());
    }

    @Test
    void failedStockInitializationRemovesCommittedNewProduct() {
        when(inventory.initializeStock(any())).thenThrow(new IllegalStateException("Inventory unavailable"));

        assertThrows(BadRequestException.class, () -> productService.createProduct(50L, request()));

        assertEquals(0, products.count());
        assertEquals(1, categories.count());
    }

    @Test
    void merchantSearchPaginatesOwnProductsIncludingInactiveAndDescriptionMatches() {
        Category category = categories.findById(categoryId).orElseThrow();
        products.saveAndFlush(Product.builder().merchantId(50L).category(category).name("Draft")
                .description("Searchable detail").price(BigDecimal.TEN).active(false).build());
        products.saveAndFlush(Product.builder().merchantId(50L).category(category).name("Another")
                .description("Searchable detail").price(BigDecimal.TEN).active(true).build());
        products.saveAndFlush(Product.builder().merchantId(99L).category(category).name("Competitor")
                .description("Searchable detail").price(BigDecimal.TEN).active(true).build());

        var result = productService.getMerchantProducts(50L, " SEARCHABLE ", PageRequest.of(0, 1));

        assertEquals(2, result.getTotalElements());
        assertEquals(2, result.getTotalPages());
        assertEquals(50L, result.getContent().get(0).getMerchantId());
        assertFalse(result.getContent().get(0).getActive());
    }

    private ProductCreateRequest request() {
        return ProductCreateRequest.builder().name("Created draft").description("Description")
                .price(BigDecimal.TEN).categoryId(categoryId).initialStock(7).active(false).build();
    }

    @Test void adminCatalogueIncludesDraftsAndProductsFromEveryMerchant(){
        Category category=categories.findById(categoryId).orElseThrow();
        products.saveAndFlush(Product.builder().merchantId(50L).category(category).name("Draft needle").description("Details").price(BigDecimal.TEN).active(false).build());
        products.saveAndFlush(Product.builder().merchantId(99L).category(category).name("Live needle").description("Details").price(BigDecimal.TEN).active(true).build());
        var result=productService.getAdminProducts(" needle ",PageRequest.of(0,1));
        assertEquals(2,result.getTotalElements());assertEquals(2,result.getTotalPages());
        assertEquals(1,productService.getAllActiveProducts(PageRequest.of(0,20)).getTotalElements());
    }
}
