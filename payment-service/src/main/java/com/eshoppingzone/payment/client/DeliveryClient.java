package com.eshoppingzone.payment.client;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.*;
@FeignClient(name="delivery-service")
public interface DeliveryClient {
 @GetMapping("/api/v1/delivery/order/{orderId}") DeliveryAccess getByOrderId(@PathVariable("orderId") Long orderId);
 record DeliveryAccess(Long deliveryAgentId, String status){}
}
