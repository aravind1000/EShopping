package com.eshoppingzone.delivery.consumer;

import com.eshoppingzone.delivery.config.RabbitMQConfig;
import com.eshoppingzone.delivery.event.OrderCancelledEvent;
import com.eshoppingzone.delivery.service.DeliveryService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OrderCancelledConsumer {

    private final DeliveryService deliveryService;

    @RabbitListener(queues = RabbitMQConfig.ORDER_CANCELLED_QUEUE)
    public void handleOrderCancelled(OrderCancelledEvent event) {
        if (event.getOrderId() != null) {
            deliveryService.cancelDeliveryForOrder(event.getOrderId(), event.getCancellationReason());
        }
    }
}
