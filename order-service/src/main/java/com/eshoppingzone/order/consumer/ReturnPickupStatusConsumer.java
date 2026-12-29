package com.eshoppingzone.order.consumer;

import com.eshoppingzone.order.config.RabbitMQConfig;
import com.eshoppingzone.order.event.ReturnPickupStatusChangedEvent;
import com.eshoppingzone.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component @RequiredArgsConstructor
public class ReturnPickupStatusConsumer {
    private final OrderService orderService;

    @RabbitListener(queues = RabbitMQConfig.RETURN_STATUS_QUEUE)
    public void statusChanged(ReturnPickupStatusChangedEvent event) {
        orderService.updateReturnPickup(event);
    }
}
