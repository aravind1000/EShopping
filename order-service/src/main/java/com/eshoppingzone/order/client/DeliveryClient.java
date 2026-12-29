package com.eshoppingzone.order.client;

import com.eshoppingzone.order.dto.DeliveryCreateRequest;
import com.eshoppingzone.order.dto.DeliveryDto;
import com.eshoppingzone.order.dto.DeliveryStatusUpdateRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "delivery-service", fallback = DeliveryClientFallback.class)
public interface DeliveryClient {

    @PostMapping("/api/v1/delivery/order/{orderId}/return")
    com.eshoppingzone.order.dto.ReturnPickupDto createReturnPickup(@PathVariable("orderId") Long orderId,
            @RequestBody com.eshoppingzone.order.dto.ReturnPickupCreateRequest request);

    @GetMapping("/api/v1/delivery/order/{orderId}/return")
    com.eshoppingzone.order.dto.ReturnPickupDto getReturnPickup(@PathVariable("orderId") Long orderId);

    @PostMapping("/api/v1/delivery")
    DeliveryDto createDelivery(@RequestBody DeliveryCreateRequest request);

    @PostMapping("/api/v1/delivery/{id}/ready-for-pickup")
    DeliveryDto markReadyForPickup(@PathVariable("id") Long id, @RequestBody DeliveryStatusUpdateRequest request);

    @GetMapping("/api/v1/delivery/order/{orderId}")
    DeliveryDto getDeliveryByOrderId(@PathVariable("orderId") Long orderId);
}
