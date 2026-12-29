package com.eshoppingzone.delivery.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "payment-service")
public interface PaymentClient {
    @GetMapping("/api/v1/payments/order/{orderId}")
    PaymentRecord getPaymentByOrderId(@PathVariable("orderId") Long orderId);

    record PaymentRecord(Long id, Long orderId, String status) { }
}
