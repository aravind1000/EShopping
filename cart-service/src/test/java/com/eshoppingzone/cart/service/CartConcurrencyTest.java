package com.eshoppingzone.cart.service;

import com.eshoppingzone.cart.client.ProductClient;
import com.eshoppingzone.cart.dto.AddToCartRequest;
import com.eshoppingzone.cart.dto.ProductDto;
import com.eshoppingzone.cart.repository.CartRepository;
import com.eshoppingzone.cart.entity.Cart;
import com.eshoppingzone.cart.service.impl.CartServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {"spring.cloud.config.enabled=false", "spring.config.import=", "spring.flyway.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:cart-concurrency;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CartServiceImpl.class)
@ContextConfiguration(classes = CartConcurrencyTest.DatabaseConfig.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CartConcurrencyTest {
    @Configuration
    @EntityScan(basePackageClasses = Cart.class)
    @EnableJpaRepositories(basePackageClasses = CartRepository.class)
    static class DatabaseConfig { }
    @Autowired CartService service;
    @Autowired CartRepository carts;
    @MockBean ProductClient products;
    @AfterEach void clean() { carts.deleteAll(); }

    @Test
    void simultaneousFirstAddsCreateOneCartAndPreserveBothQuantities() throws Exception {
        when(products.getProductById(10L)).thenReturn(ProductDto.builder().id(10L).name("Product")
                .active(true).price(BigDecimal.TEN).build());
        var executor = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        Callable<Void> add = () -> { ready.countDown(); start.await();
            service.addItemToCart(100L, AddToCartRequest.builder().productId(10L).quantity(1).build()); return null; };
        try {
            var first = executor.submit(add); var second = executor.submit(add);
            assertTrue(ready.await(5, TimeUnit.SECONDS)); start.countDown();
            first.get(20, TimeUnit.SECONDS); second.get(20, TimeUnit.SECONDS);
        } finally { start.countDown(); executor.shutdownNow(); }
        var cart = service.getCart(100L);
        assertEquals(1, carts.count()); assertEquals(1, cart.getItems().size());
        assertEquals(2, cart.getTotalItems()); assertEquals(new BigDecimal("20.00"), cart.getTotalAmount());
    }
}
