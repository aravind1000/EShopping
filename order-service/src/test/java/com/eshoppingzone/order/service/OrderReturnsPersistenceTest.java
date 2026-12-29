package com.eshoppingzone.order.service;

import com.eshoppingzone.order.client.*;
import com.eshoppingzone.order.dto.*;
import com.eshoppingzone.order.entity.*;
import com.eshoppingzone.order.enums.*;
import com.eshoppingzone.order.exception.*;
import com.eshoppingzone.order.repository.OrderRepository;
import com.eshoppingzone.order.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = {
        "spring.cloud.config.enabled=false", "spring.config.import=", "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:order_returns_isolated;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none", "spring.jpa.show-sql=false", "spring.flyway.enabled=true",
        "app.jwt.secret=test-return-secret-with-at-least-32-characters", "app.returns.window-days=7"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(OrderServiceImpl.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OrderReturnsPersistenceTest {
    @Test void concurrentReadReconciliationDoesNotWriteOrRaceOnTheStoredOrder() throws Exception {
        jdbc.update("update orders set delivered_at = null where id = ?", orderId);
        Long initialVersion = jdbc.queryForObject("select version from orders where id = ?", Long.class, orderId);
        Instant deliveredAt = Instant.now().minus(1, ChronoUnit.DAYS);
        when(delivery.getDeliveryByOrderId(orderId)).thenReturn(DeliveryDto.builder().orderId(orderId)
                .status(DeliveryStatus.DELIVERED).deliveredAt(deliveredAt).build());
        var executor = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var results = executor.invokeAll(java.util.stream.IntStream.range(0, 12)
                    .<java.util.concurrent.Callable<OrderDto>>mapToObj(i -> () -> i % 2 == 0
                            ? service.getAllOrders(null, org.springframework.data.domain.PageRequest.of(0, 100)).stream()
                                .filter(value -> value.getId().equals(orderId)).findFirst().orElseThrow()
                            : service.getMerchantOrders(200L, org.springframework.data.domain.PageRequest.of(0, 100)).stream()
                                .filter(value -> value.getId().equals(orderId)).findFirst().orElseThrow()).toList());
            for (var result : results) assertNotNull(result.get().getDeliveredAt());
        } finally { executor.shutdownNow(); }
        assertNull(jdbc.queryForObject("select delivered_at from orders where id = ?", java.sql.Timestamp.class, orderId));
        assertEquals(initialVersion, jdbc.queryForObject("select version from orders where id = ?", Long.class, orderId));
    }
    @Autowired OrderService service;
    @Autowired OrderRepository orders;
    @Autowired JdbcTemplate jdbc;
    @MockBean ProductClient products;
    @MockBean InventoryClient inventory;
    @MockBean PaymentClient payments;
    @MockBean DeliveryClient delivery;
    @MockBean ProfileClient profiles;
    @MockBean RabbitTemplate rabbit;
    private Long orderId;
    private Long returnId;

    @BeforeEach void setup() {
        String databaseUrl = jdbc.execute((java.sql.Connection connection) -> connection.getMetaData().getURL());
        assertTrue(databaseUrl.startsWith("jdbc:h2:mem:order_returns_isolated"));
        Order order = Order.builder().orderNumber("ORD-RET-" + java.util.UUID.randomUUID().toString().substring(0, 8))
                .customerId(300L).status(OrderStatus.DELIVERED).paymentMethod(PaymentMethod.WALLET)
                .deliveredAt(Instant.now().minus(1, ChronoUnit.DAYS)).totalAmount(new BigDecimal("560.00")).build();
        OrderItem item = OrderItem.builder().order(order).productId(900L).productName("Return lifecycle item")
                .merchantId(200L).quantity(2).unitPrice(new BigDecimal("250.00")).totalPrice(new BigDecimal("500.00")).build();
        order.setItems(List.of(item));
        orderId = orders.saveAndFlush(order).getId();
    }

    private void requestAndApprove() {
        var requested = service.requestReturn(orderId, OrderReturnCreateRequest.builder()
                .reason("The delivered item is damaged").remarks("Broken packaging").build(), 300L);
        returnId = requested.getReturnRequest().getId();
        assertNotNull(returnId);
        assertThrows(ConflictException.class, () -> service.requestReturn(orderId,
                OrderReturnCreateRequest.builder().reason("Duplicate return request").build(), 300L));
        when(delivery.createReturnPickup(eq(orderId), any())).thenReturn(ReturnPickupDto.builder().id(700L)
                .orderId(orderId).returnRequestId(returnId).status("AVAILABLE").build());
        service.reviewReturn(orderId, OrderReturnReviewRequest.builder().approved(true).remarks("Return accepted").build(), 100L);
        var persisted = service.getOrderById(orderId, 300L, UserRole.CUSTOMER);
        assertEquals(ReturnStatus.APPROVED, persisted.getReturnRequest().getStatus());
        assertEquals("Broken packaging", persisted.getReturnRequest().getCustomerRemarks());
        when(delivery.getReturnPickup(orderId)).thenReturn(ReturnPickupDto.builder().id(700L).orderId(orderId)
                .returnRequestId(returnId).status("RETURNED_TO_MERCHANT").pickedUpAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .returnedAt(Instant.now()).build());
        when(payments.getPaymentByOrderId(orderId)).thenReturn(PaymentDto.builder().id(800L).orderId(orderId).customerId(300L)
                .amount(new BigDecimal("560.00")).status(PaymentStatus.SUCCESS).build());
        when(payments.refundReturnedOrder(eq(800L), any(), anyString())).thenReturn(RefundDto.builder().id(1000L)
                .amount(new BigDecimal("560.00")).status(RefundStatus.SUCCESS).build());
    }

    @Test void migrationsAndPersistenceSupportTheFullReturnLifecycleAndCompletionRetry() {
        assertEquals(1, jdbc.queryForObject("select count(*) from \"flyway_schema_history\" where \"version\" = '4' and \"success\" = true", Integer.class));
        requestAndApprove();
        var result = service.completeReturn(orderId, OrderReturnCompleteRequest.builder().remarks("Received and checked").build());
        assertEquals(OrderStatus.RETURNED, result.getStatus());
        var persisted = service.getOrderById(orderId, 300L, UserRole.CUSTOMER);
        assertEquals(ReturnStatus.COMPLETED, persisted.getReturnRequest().getStatus());
        assertEquals(new BigDecimal("560.00"), persisted.getReturnRequest().getRefundAmount());
        assertNotNull(persisted.getReturnRequest().getRestockedAt());
        service.completeReturn(orderId, null);
        verify(payments, times(1)).refundReturnedOrder(eq(800L), any(), anyString());
        verify(inventory, times(1)).releaseStock(argThat(request -> request.getOrderId().equals(orderId)
                && request.getItems().get(0).getProductId().equals(900L) && request.getItems().get(0).getQuantity() == 2));
        assertThrows(BadRequestException.class, () -> service.cancelOrder(orderId, null, 300L, UserRole.CUSTOMER));
    }

    @Test void failedRestockRollsBackCompletionAndRetryUsesTheSameSignedRefundContext() {
        requestAndApprove();
        doThrow(new IllegalStateException("Inventory unavailable")).doNothing().when(inventory).releaseStock(any());
        assertThrows(BadRequestException.class, () -> service.completeReturn(orderId, null));
        assertEquals(OrderStatus.DELIVERED, orders.findById(orderId).orElseThrow().getStatus());
        assertNull(jdbc.queryForObject("select completed_at from order_returns where id = ?", java.sql.Timestamp.class, returnId));
        when(payments.getPaymentByOrderId(orderId)).thenReturn(PaymentDto.builder().id(800L).orderId(orderId).customerId(300L)
                .amount(new BigDecimal("560.00")).status(PaymentStatus.REFUNDED).build());
        assertEquals(OrderStatus.RETURNED, service.completeReturn(orderId, null).getStatus());
        verify(payments, times(2)).refundReturnedOrder(eq(800L), argThat(request -> request.getReturnId().equals(returnId)
                && request.getAmount().compareTo(new BigDecimal("560")) == 0), anyString());
        assertEquals(1, jdbc.queryForObject("select count(*) from order_returns where order_id = ?", Integer.class, orderId));
    }
}
