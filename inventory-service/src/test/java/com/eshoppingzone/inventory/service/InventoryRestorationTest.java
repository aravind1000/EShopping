package com.eshoppingzone.inventory.service;

import com.eshoppingzone.inventory.dto.StockConfirmRequest;
import com.eshoppingzone.inventory.dto.StockReleaseRequest;
import com.eshoppingzone.inventory.dto.StockReservationRequest;
import com.eshoppingzone.inventory.dto.StockUpdateRequest;
import com.eshoppingzone.inventory.entity.Inventory;
import com.eshoppingzone.inventory.event.InventoryEventPublisher;
import com.eshoppingzone.inventory.repository.InventoryRepository;
import com.eshoppingzone.inventory.service.impl.InventoryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:inventory-restoration;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.flyway.enabled=false", "spring.cloud.config.enabled=false", "eureka.client.enabled=false"
})
@Import(InventoryServiceImpl.class)
@ContextConfiguration(classes = InventoryRestorationTest.DatabaseConfig.class)
class InventoryRestorationTest {
    @Configuration
    @EntityScan(basePackageClasses = Inventory.class)
    @EnableJpaRepositories(basePackageClasses = InventoryRepository.class)
    static class DatabaseConfig { }

    @Autowired private InventoryService inventoryService;
    @Autowired private InventoryRepository inventoryRepository;
    @MockBean private InventoryEventPublisher eventPublisher;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private com.eshoppingzone.inventory.repository.InventoryHistoryRepository historyRepository;

    @BeforeEach
    void setUp() {
        inventoryRepository.saveAndFlush(Inventory.builder().productId(10L).availableStock(10).build());
    }

    @Test
    void cancellationRestoresConfirmedStockOnceAndPreservesOtherOrdersReservations() {
        reserve(1001L, 2);
        reserve(1002L, 3);
        inventoryService.confirmStock(StockConfirmRequest.builder().orderId(1001L).items(items(2)).build());

        inventoryService.releaseStock(release(1001L, 2));
        inventoryService.releaseStock(release(1001L, 2));

        Inventory stock = inventoryRepository.findByProductId(10L).orElseThrow();
        assertEquals(7, stock.getAvailableStock());
        assertEquals(3, stock.getReservedStock());
        assertEquals(0, stock.getSoldStock());
    }

    @Test
    void paymentFailureReleasesOnlyItsReservationAndRetryDoesNotTouchAnotherOrder() {
        reserve(1001L, 2);
        reserve(1002L, 3);

        inventoryService.releaseStock(release(1001L, 2));
        inventoryService.releaseStock(release(1001L, 2));
        inventoryService.releaseStock(release(9999L, 3));

        Inventory stock = inventoryRepository.findByProductId(10L).orElseThrow();
        assertEquals(7, stock.getAvailableStock());
        assertEquals(3, stock.getReservedStock());
        assertEquals(0, stock.getSoldStock());
    }

    @Test
    void reservationAndConfirmationRetriesPreserveAnotherOrdersReservedStock() {
        reserve(1001L, 2);
        reserve(1002L, 3);
        reserve(1001L, 2);
        var confirmation = StockConfirmRequest.builder().orderId(1001L).items(items(2)).build();
        inventoryService.confirmStock(confirmation);
        inventoryService.confirmStock(confirmation);
        Inventory stock = inventoryRepository.findByProductId(10L).orElseThrow();
        assertEquals(5, stock.getAvailableStock());
        assertEquals(3, stock.getReservedStock());
        assertEquals(2, stock.getSoldStock());
        assertEquals(2, historyRepository.findByOrderId(1001L).size());
    }

    @Test
    void duplicateProductLinesAreValidatedAsOneQuantity() {
        var response = inventoryService.reserveStock(StockReservationRequest.builder().orderId(1001L)
                .items(List.of(items(6).get(0), items(6).get(0))).build());
        assertFalse(response.isSuccessful());
        assertEquals(10, inventoryRepository.findByProductId(10L).orElseThrow().getAvailableStock());
        assertTrue(historyRepository.findByOrderId(1001L).isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void manualStockUpdateSerializesCheckoutReservationAndPreservesCounters() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var manualSaved = new CountDownLatch(1);
        var releaseManual = new CountDownLatch(1);
        var reservationStarted = new CountDownLatch(1);
        try {
            var manual = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                inventoryService.updateStock(StockUpdateRequest.builder().productId(10L).availableStock(20).build());
                manualSaved.countDown();
                try {
                    if (!releaseManual.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Reservation did not start");
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            }));
            assertTrue(manualSaved.await(10, TimeUnit.SECONDS));
            var checkout = executor.submit(() -> {
                reservationStarted.countDown();
                return inventoryService.reserveStock(StockReservationRequest.builder().orderId(2001L).items(items(3)).build());
            });
            assertTrue(reservationStarted.await(10, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> checkout.get(250, TimeUnit.MILLISECONDS), "Checkout must wait for the merchant stock update");
            releaseManual.countDown();
            manual.get(10, TimeUnit.SECONDS);
            assertTrue(checkout.get(10, TimeUnit.SECONDS).isSuccessful());
            var current = inventoryRepository.findByProductId(10L).orElseThrow();
            assertEquals(17, current.getAvailableStock());
            assertEquals(3, current.getReservedStock());
            assertEquals(0, current.getSoldStock());
        } finally {
            releaseManual.countDown();
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
            historyRepository.deleteAll();
            inventoryRepository.deleteAll();
        }
    }

    private void reserve(Long orderId, int quantity) {
        assertTrue(inventoryService.reserveStock(StockReservationRequest.builder()
                .orderId(orderId).items(items(quantity)).build()).isSuccessful());
    }

    private StockReleaseRequest release(Long orderId, int quantity) {
        return StockReleaseRequest.builder().orderId(orderId).items(items(quantity)).build();
    }

    private List<StockReservationRequest.StockItemRequest> items(int quantity) {
        return List.of(StockReservationRequest.StockItemRequest.builder().productId(10L).quantity(quantity).build());
    }
}
