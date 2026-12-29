package com.eshoppingzone.payment.service;
import com.eshoppingzone.payment.client.DeliveryClient;
import com.eshoppingzone.payment.dto.PaymentDto;
import com.eshoppingzone.payment.enums.UserRole;
import com.eshoppingzone.payment.exception.ForbiddenException;
import com.eshoppingzone.payment.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor
public class PaymentAccess {
 private final DeliveryClient deliveryClient;
 @org.springframework.beans.factory.annotation.Value("${app.jwt.secret}") private String refundSecret;
 public void requireCustomer(Long customerId){
  if(SecurityUtils.getCurrentUserRole()!=UserRole.ADMIN && !(SecurityUtils.getCurrentUserRole()==UserRole.CUSTOMER && SecurityUtils.getCurrentUserId().equals(customerId)))throw new ForbiddenException("You cannot change another account's payment.");
 }
 public void requireRead(PaymentDto payment){
  if(SecurityUtils.getCurrentUserRole()==UserRole.DELIVERY_AGENT){requireAssigned(payment,false);return;}
  requireCustomer(payment.getCustomerId());
 }
 public void requireRefund(PaymentDto payment, java.math.BigDecimal amount, String proof){
  requireRefund(payment, amount, proof, null, null);
 }
 public void requireRefund(PaymentDto payment, java.math.BigDecimal amount, String proof, Long returnId, String returnProof){
  requireCustomer(payment.getCustomerId());
  if(amount == null || payment.getAmount() == null || amount.signum() <= 0 || amount.compareTo(payment.getAmount()) != 0)
   throw new ForbiddenException("Refund must match the full payment amount.");
  if(returnId != null || returnProof != null){
   if(!com.eshoppingzone.payment.security.ReturnRefundProof.valid(refundSecret,returnProof,payment.getId(),payment.getOrderId(),payment.getCustomerId(),returnId,amount,java.time.Instant.now()))
    throw new ForbiddenException("Delivered-order refunds require an approved and received order return.");
   return;
  }
  if(SecurityUtils.getCurrentUserRole() == UserRole.ADMIN){
   DeliveryClient.DeliveryAccess delivery;
   try { delivery = deliveryClient.getByOrderId(payment.getOrderId()); }
   catch(Exception ex){throw new ForbiddenException("Unable to verify delivery before refund. Retry through order cancellation.");}
   if(delivery == null || "DELIVERED".equals(delivery.status())) throw new ForbiddenException("Delivered payments cannot be refunded through cancellation.");
   return;
  }
  if(!com.eshoppingzone.payment.security.CancellationRefundProof.valid(refundSecret,proof,payment.getId(),payment.getOrderId(),payment.getCustomerId(),amount,java.time.Instant.now()))
   throw new ForbiddenException("Refunds must be requested through order cancellation.");
 }
 public void requireAssigned(PaymentDto payment,boolean collecting){
  if(SecurityUtils.getCurrentUserRole()==UserRole.ADMIN)return;
  if(SecurityUtils.getCurrentUserRole()!=UserRole.DELIVERY_AGENT)throw new ForbiddenException("Only the assigned courier can collect this payment.");
  DeliveryClient.DeliveryAccess delivery;
  try { delivery=deliveryClient.getByOrderId(payment.getOrderId()); }
  catch(feign.FeignException.Forbidden | feign.FeignException.NotFound ex){throw new ForbiddenException("You are not assigned to this delivery.");}
  if(delivery==null || !SecurityUtils.getCurrentUserId().equals(delivery.deliveryAgentId()))throw new ForbiddenException("You are not assigned to this delivery.");
  if(collecting && !java.util.Set.of("OUT_FOR_DELIVERY","DELIVERED").contains(delivery.status()))throw new ForbiddenException("COD can only be collected during delivery.");
 }
}
