package com.eshoppingzone.notification.consumer;

import com.eshoppingzone.notification.config.RabbitMQConfig;
import com.eshoppingzone.notification.entity.NotificationEventReceipt;
import com.eshoppingzone.notification.enums.*;
import com.eshoppingzone.notification.event.*;
import com.eshoppingzone.notification.repository.NotificationEventReceiptRepository;
import com.eshoppingzone.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.stream.Collectors;

@Component @RequiredArgsConstructor
public class NotificationConsumer {
 private final NotificationService notificationService;
 private final NotificationEventReceiptRepository receipts;
 private boolean first(BaseEvent event){
  if(event.getEventId()==null || event.getEventId().isBlank()) return true;
  String key=event.getClass().getSimpleName()+":"+event.getEventId();
  if(receipts.existsById(key)) return false;
  receipts.saveAndFlush(new NotificationEventReceipt(key)); return true;
 }
 private void inbox(Long userId,String subject,String content,String type){
  if(userId!=null) notificationService.createAndSend("",userId,subject,content,NotificationChannel.IN_APP,type);
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.USER_REGISTERED_QUEUE)
 public void handleUserRegistered(UserRegisteredEvent event){
  if(!first(event))return;
  boolean pending=event.getRole()==UserRole.MERCHANT || event.getRole()==UserRole.DELIVERY_AGENT;
  inbox(event.getUserId(),"Welcome to EShopping Zone, "+event.getUsername()+"!",
   "Your account "+event.getEmail()+" has been created. "+(pending&&!event.isEnabled()?"Your partner account is pending administrator approval.":"Your account is active."),"USER_REGISTERED");
  if(pending && !event.isEnabled() && event.getAdminIds()!=null) for(Long id:new HashSet<>(event.getAdminIds()))
   inbox(id,"Partner approval required",event.getUsername()+" registered as "+event.getRole()+" and is awaiting approval.","PARTNER_APPROVAL_REQUIRED");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.ACCOUNT_STATUS_QUEUE)
 public void handleAccountStatusChanged(UserAccountStatusChangedEvent event){
  if(!first(event))return;
  inbox(event.getUserId(),"Account status updated", "Your account status is "+event.getAccountStatus()+". Access is "+(event.isEnabled()?"enabled.":"disabled."),"ACCOUNT_STATUS_CHANGED");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.PASSWORD_RESET_QUEUE)
 public void handlePasswordResetRequested(PasswordResetRequestedEvent event){
  if(!first(event))return;
  notificationService.createAndSend(event.getEmail(),event.getUserId(),"Security Verification: Password Reset Request",
   "A password reset was requested. Use this link before it expires: "+event.getResetUrl(),NotificationChannel.EMAIL,"PASSWORD_RESET_REQUEST");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.PASSWORD_COMPLETED_QUEUE)
 public void handlePasswordResetCompleted(PasswordResetCompletedEvent event){
  if(first(event))inbox(event.getUserId(),"Password changed","Your password has been changed. Contact support if you did not make this change.","PASSWORD_CHANGED");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.ORDER_QUEUE)
 public void handleOrderConfirmed(OrderConfirmedEvent event){
  if(!first(event))return;
  String order=event.getOrderNumber();
  boolean cod=event.getPaymentMethod()==PaymentMethod.COD || event.getPaymentMethod()==PaymentMethod.CASH_ON_DELIVERY;
  inbox(event.getCustomerId(),"Order confirmed: #"+order,"Your order #"+order+" is confirmed. Total: INR "+event.getTotalAmount()+". "+(cod?"Payment is due on delivery.":"Payment method: "+(event.getPaymentMethod()==null?"see order details":event.getPaymentMethod())+"."),"ORDER_CONFIRMED");
  if(event.getItems()!=null){
   Map<Long,List<OrderConfirmedEvent.OrderItemSummary>> groups=event.getItems().stream().filter(i->i.getMerchantId()!=null).collect(Collectors.groupingBy(OrderConfirmedEvent.OrderItemSummary::getMerchantId));
   groups.forEach((merchant,items)->inbox(merchant,"New order #"+order,items.stream().map(i->i.getProductName()+" x "+i.getQuantity()).collect(Collectors.joining(", ")),"MERCHANT_ORDER_NEW"));
  }
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.ORDER_CANCELLED_QUEUE)
 public void handleOrderCancelled(OrderCancelledEvent event){
  if(!first(event))return;
  inbox(event.getCustomerId(),"Order cancelled: #"+event.getOrderNumber(),"Your order was cancelled. "+Objects.toString(event.getCancellationReason(),""),"ORDER_CANCELLED");
  if(event.getMerchantIds()!=null)for(Long merchant:new HashSet<>(event.getMerchantIds()))inbox(merchant,"Order cancelled: #"+event.getOrderNumber(),"Stop preparing this order. "+Objects.toString(event.getCancellationReason(),""),"MERCHANT_ORDER_CANCELLED");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.WALLET_TOPUP_QUEUE)
 public void handleWalletTopUp(WalletTopUpEvent event){if(first(event))inbox(event.getUserId(),"Wallet credited","INR "+event.getAmount()+" was added to your wallet.","WALLET_TOPUP");}
 @Transactional @RabbitListener(queues=RabbitMQConfig.PAYMENT_QUEUE)
 public void handlePaymentSuccess(PaymentSuccessEvent event){
  if(first(event))inbox(event.getCustomerId(),"Payment received","Payment of INR "+event.getAmount()+" was received for order #"+event.getOrderId()+".","PAYMENT_SUCCESS");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.REFUND_QUEUE)
 public void handleRefundCompleted(RefundCompletedEvent event){
  if(first(event))inbox(event.getCustomerId(),"Refund completed","INR "+event.getAmount()+" was refunded for order #"+event.getOrderId()+".","REFUND_COMPLETED");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.DELIVERY_QUEUE)
 public void handleDeliveryStatusChanged(DeliveryStatusChangedEvent event){
  if(!first(event))return;
  String subject="Order #"+event.getOrderId()+": "+event.getNewStatus();
  String body="Delivery status: "+event.getNewStatus()+". "+Objects.toString(event.getRemarks(),"");
  Set<Long> recipients=new HashSet<>();
  if(event.getCustomerId()!=null)recipients.add(event.getCustomerId());
  if(event.getMerchantId()!=null)recipients.add(event.getMerchantId());
  if(event.getDeliveryAgentId()!=null)recipients.add(event.getDeliveryAgentId());
  if(event.getNewStatus()==DeliveryStatus.AVAILABLE && event.getAvailableAgentIds()!=null)for(Long id:new HashSet<>(event.getAvailableAgentIds())){
   if(id!=null&&!recipients.contains(id))inbox(id,"Delivery available", "A prepared order #"+event.getOrderId()+" is available to accept.","DELIVERY_AVAILABLE");
  }
  recipients.forEach(id->inbox(id,subject,body,event.getNewStatus()==DeliveryStatus.DELIVERED?"ORDER_DELIVERED":"DELIVERY_STATUS"));
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.INVENTORY_QUEUE)
 public void handleLowStock(LowStockEvent event){
  if(!first(event))return;
  String subject="Low stock: product #"+event.getProductId();
  String content="Available stock is "+event.getAvailableStock()+" (threshold "+event.getThreshold()+").";
  if(event.getMerchantId()!=null)inbox(event.getMerchantId(),subject,content,"LOW_STOCK_ALERT");
  else notificationService.createAndSend("",null,subject,content,NotificationChannel.IN_APP,"LOW_STOCK_ALERT");
 }
 @Transactional @RabbitListener(queues=RabbitMQConfig.RETURN_PICKUP_QUEUE)
 public void handleReturnPickupStatusChanged(ReturnPickupStatusChangedEvent event){
  if(event.getOrderId()==null || event.getStatus()==null || !first(event))return;
  Set<Long> recipients=new HashSet<>();
  if(event.getCustomerId()!=null)recipients.add(event.getCustomerId());
  if(event.getMerchantId()!=null)recipients.add(event.getMerchantId());
  if(event.getDeliveryAgentId()!=null)recipients.add(event.getDeliveryAgentId());
  String status=event.getStatus().replace('_',' ').toLowerCase(Locale.ROOT);
  recipients.forEach(id->inbox(id,"Return for order #"+event.getOrderId(),"Return pickup status: "+status+". "+Objects.toString(event.getRemarks(),""),"ORDER_RETURN_PICKUP"));
 }
}
