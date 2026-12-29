package com.eshoppingzone.delivery.service;

import com.eshoppingzone.delivery.entity.DeliveryOutboxEvent;
import com.eshoppingzone.delivery.repository.DeliveryOutboxRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.nio.charset.StandardCharsets;

/** Shipment changes and their messages commit together; broker outages leave retriable messages. */
@Service @RequiredArgsConstructor @Slf4j
public class DeliveryEventOutbox {
    private final DeliveryOutboxRepository repository;
    private final ObjectMapper objectMapper;
    private final RabbitTemplate rabbitTemplate;
    @Value("${app.rabbitmq.exchange:eshoppingzone.exchange}") private String exchange;

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String routingKey, Object event) {
        try { repository.save(new DeliveryOutboxEvent(routingKey, objectMapper.writeValueAsString(event))); }
        catch (JsonProcessingException ex) { throw new IllegalStateException("Could not record delivery status event", ex); }
    }

    @Scheduled(initialDelayString = "${app.delivery.outbox-delay-ms:1000}", fixedDelayString = "${app.delivery.outbox-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        for (DeliveryOutboxEvent event : repository.findPendingForUpdate(PageRequest.of(0, 25))) {
            MessageProperties properties = new MessageProperties();
            properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
            try {
                rabbitTemplate.invoke(operations -> {
                    operations.send(exchange, event.getRoutingKey(), new Message(event.getPayload().getBytes(StandardCharsets.UTF_8), properties));
                    operations.waitForConfirmsOrDie(5000);
                    return true;
                });
                repository.delete(event);
            } catch (RuntimeException ex) {
                // Keep this event and the remaining ordered events for the next attempt.
                log.warn("Delivery status event {} remains queued: {}", event.getId(), ex.getMessage());
                break;
            }
        }
    }
}
