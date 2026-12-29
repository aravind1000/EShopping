package com.eshoppingzone.wallet.event;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.event.*;
@Component @RequiredArgsConstructor @Slf4j
public class WalletNotificationPublisher {
 private final RabbitTemplate rabbit;
 @Value("${app.rabbitmq.exchange:eshoppingzone.exchange}") private String exchange;
 @TransactionalEventListener(phase=TransactionPhase.AFTER_COMMIT)
 public void credited(WalletTopUpRecorded event){
  try{rabbit.convertAndSend(exchange,"wallet.topup",java.util.Map.of("eventId",event.reference(),"userId",event.userId(),"amount",event.amount()));}
  catch(Exception ex){log.error("Could not publish wallet credit notification for user {}",event.userId(),ex);}
 }
}
