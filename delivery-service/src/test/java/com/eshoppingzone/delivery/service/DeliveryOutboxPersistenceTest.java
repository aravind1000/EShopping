package com.eshoppingzone.delivery.service;

import com.eshoppingzone.delivery.client.*;
import com.eshoppingzone.delivery.dto.DeliveryStatusUpdateRequest;
import com.eshoppingzone.delivery.entity.Delivery;
import com.eshoppingzone.delivery.enums.*;
import com.eshoppingzone.delivery.repository.*;
import com.eshoppingzone.delivery.service.impl.DeliveryServiceImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DataJpaTest(showSql = false, properties = {
        "spring.cloud.config.enabled=false", "spring.config.import=", "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:delivery_outbox_isolated;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=true", "app.delivery.outbox-delay-ms=3600000"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({DeliveryEventOutbox.class, DeliveryServiceImpl.class, DeliveryOutboxPersistenceTest.JsonConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class DeliveryOutboxPersistenceTest {
    @org.springframework.boot.test.context.TestConfiguration static class JsonConfiguration { @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); } }
    @Autowired DeliveryEventOutbox outbox;
    @Autowired DeliveryService service;
    @Autowired DeliveryRepository deliveries;
    @Autowired DeliveryOutboxRepository events;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired JdbcTemplate jdbc;
    @MockBean RabbitTemplate rabbit;
    @MockBean AuthClient auth;
    @MockBean PaymentClient payments;
    private Long deliveryId;

    @BeforeEach void setup() {
        String databaseUrl = jdbc.execute((java.sql.Connection c) -> c.getMetaData().getURL());
        assertTrue(databaseUrl.startsWith("jdbc:h2:mem:delivery_outbox_isolated"));
        events.deleteAll();
        deliveryId = deliveries.saveAndFlush(Delivery.builder().orderId(System.nanoTime()).trackingNumber("TEST-" + UUID.randomUUID())
                .status(DeliveryStatus.ASSIGNED).shippingAddressSnapshot("Isolated address").deliveryAgentId(4L).build()).getId();
    }

    private void pickup() { service.updateDeliveryStatus(deliveryId, DeliveryStatusUpdateRequest.builder()
            .status(DeliveryStatus.PICKED_UP).build(), 4L, UserRole.DELIVERY_AGENT); }

    @Test void aRolledBackShipmentChangeCannotPublishAnEvent() {
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(transactionManager).execute(status -> {
            pickup();
            throw new IllegalStateException("Simulated transaction failure");
        }));
        assertEquals(DeliveryStatus.ASSIGNED, deliveries.findById(deliveryId).orElseThrow().getStatus());
        assertEquals(0, events.count());
        outbox.publishPending();
        verifyNoInteractions(rabbit);
    }

    @Test void brokerFailureKeepsCommittedEventsUntilAConfirmedRetry() {
        pickup();
        service.updateDeliveryStatus(deliveryId, DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.OUT_FOR_DELIVERY).build(), 4L, UserRole.DELIVERY_AGENT);
        assertEquals(2, events.count());
        when(rabbit.invoke(any())).thenThrow(new IllegalStateException("Broker unavailable"));
        outbox.publishPending();
        assertEquals(2, events.count());
        assertEquals(DeliveryStatus.OUT_FOR_DELIVERY, deliveries.findById(deliveryId).orElseThrow().getStatus());
        RabbitOperations operations = mock(RabbitOperations.class);
        doAnswer(invocation -> {
            RabbitOperations.OperationsCallback<?> callback = invocation.getArgument(0);
            return callback.doInRabbit(operations);
        }).when(rabbit).invoke(any());
        outbox.publishPending();
        assertEquals(0, events.count());
        var order = inOrder(operations);
        order.verify(operations).send(eq("eshoppingzone.exchange"), eq("delivery.status.changed"), argThat((Message message) ->
                new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains("\"newStatus\":\"PICKED_UP\"")));
        order.verify(operations).waitForConfirmsOrDie(5000);
        order.verify(operations).send(eq("eshoppingzone.exchange"), eq("delivery.status.changed"), argThat((Message message) ->
                new String(message.getBody(), java.nio.charset.StandardCharsets.UTF_8).contains("\"newStatus\":\"OUT_FOR_DELIVERY\"")));
        order.verify(operations).waitForConfirmsOrDie(5000);
    }
}
