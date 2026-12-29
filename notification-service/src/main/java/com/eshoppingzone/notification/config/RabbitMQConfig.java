package com.eshoppingzone.notification.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    @Value("${app.rabbitmq.exchange:eshoppingzone.exchange}")
    private String exchange;

    public static final String USER_REGISTERED_QUEUE = "notification.user.registered.queue";
    public static final String PASSWORD_RESET_QUEUE = "notification.password.reset.request.v2.queue";
    public static final String ORDER_QUEUE = "notification.order.confirmed.v2.queue";
    public static final String WALLET_TOPUP_QUEUE = "notification.wallet.topup.queue";
    @Bean public Queue walletTopupQueue(){return QueueBuilder.durable(WALLET_TOPUP_QUEUE).build();}
    @Bean public Binding walletTopupBinding(Queue walletTopupQueue, TopicExchange notificationExchange){return BindingBuilder.bind(walletTopupQueue).to(notificationExchange).with("wallet.topup");}
    public static final String PAYMENT_QUEUE = "notification.payment.queue";
    public static final String REFUND_QUEUE = "notification.refund.queue";
    public static final String DELIVERY_QUEUE = "notification.delivery.queue";
    public static final String RETURN_PICKUP_QUEUE = "notification.return.pickup.queue";
    @Bean public Queue returnPickupQueue() { return QueueBuilder.durable(RETURN_PICKUP_QUEUE).build(); }
    @Bean public Binding returnPickupBinding(Queue returnPickupQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(returnPickupQueue).to(notificationExchange).with("return.pickup.status.changed");
    }
    public static final String INVENTORY_QUEUE = "notification.inventory.queue";

    @Bean
    public TopicExchange notificationExchange() {
        return new TopicExchange(exchange);
    }

    @Bean
    public Queue userRegisteredQueue() {
        return QueueBuilder.durable(USER_REGISTERED_QUEUE).build();
    }

    @Bean
    public Binding userRegisteredBinding(Queue userRegisteredQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(userRegisteredQueue).to(notificationExchange).with("auth.user.registered");
    }

    @Bean
    public Queue passwordResetQueue() {
        return QueueBuilder.durable(PASSWORD_RESET_QUEUE).build();
    }

    @Bean
    public Binding passwordResetBinding(Queue passwordResetQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(passwordResetQueue).to(notificationExchange).with("auth.password.reset.requested");
    }

    @Bean
    public Queue orderQueue() {
        return QueueBuilder.durable(ORDER_QUEUE).build();
    }

    @Bean
    public Binding orderBinding(Queue orderQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(orderQueue).to(notificationExchange).with("order.confirmed");
    }

    public static final String ORDER_CANCELLED_QUEUE = "notification.order.cancelled.queue";
    public static final String ACCOUNT_STATUS_QUEUE = "notification.account.status.queue";
    public static final String PASSWORD_COMPLETED_QUEUE = "notification.password.completed.queue";
    @Bean public Queue orderCancelledQueue(){return QueueBuilder.durable(ORDER_CANCELLED_QUEUE).build();}
    @Bean public Binding orderCancelledBinding(Queue orderCancelledQueue, TopicExchange notificationExchange){return BindingBuilder.bind(orderCancelledQueue).to(notificationExchange).with("order.cancelled");}
    @Bean public Queue accountStatusQueue(){return QueueBuilder.durable(ACCOUNT_STATUS_QUEUE).build();}
    @Bean public Binding accountStatusBinding(Queue accountStatusQueue, TopicExchange notificationExchange){return BindingBuilder.bind(accountStatusQueue).to(notificationExchange).with("auth.user.status.changed");}
    @Bean public Queue passwordCompletedQueue(){return QueueBuilder.durable(PASSWORD_COMPLETED_QUEUE).build();}
    @Bean public Binding passwordCompletedBinding(Queue passwordCompletedQueue, TopicExchange notificationExchange){return BindingBuilder.bind(passwordCompletedQueue).to(notificationExchange).with("auth.password.reset.completed");}

    @Bean
    public Queue paymentQueue() {
        return QueueBuilder.durable(PAYMENT_QUEUE).build();
    }

    @Bean
    public Binding paymentBinding(Queue paymentQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(paymentQueue).to(notificationExchange).with("payment.success");
    }

    @Bean
    public Queue refundQueue() {
        return QueueBuilder.durable(REFUND_QUEUE).build();
    }

    @Bean
    public Binding refundBinding(Queue refundQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(refundQueue).to(notificationExchange).with("payment.refund.#");
    }

    @Bean
    public Queue deliveryQueue() {
        return QueueBuilder.durable(DELIVERY_QUEUE).build();
    }

    @Bean
    public Binding deliveryBinding(Queue deliveryQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(deliveryQueue).to(notificationExchange).with("delivery.status.#");
    }

    @Bean
    public Queue inventoryQueue() {
        return QueueBuilder.durable(INVENTORY_QUEUE).build();
    }

    @Bean
    public Binding inventoryBinding(Queue inventoryQueue, TopicExchange notificationExchange) {
        return BindingBuilder.bind(inventoryQueue).to(notificationExchange).with("inventory.low.#");
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        converter.setAlwaysConvertToInferredType(true);
        return converter;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        return template;
    }
}
