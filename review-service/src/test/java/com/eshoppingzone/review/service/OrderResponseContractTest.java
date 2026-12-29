package com.eshoppingzone.review.service;

import com.eshoppingzone.review.dto.OrderDto;
import com.eshoppingzone.review.enums.OrderStatus;
import com.eshoppingzone.review.enums.PaymentMethod;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OrderResponseContractTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void readsCashOnDeliveryOrdersReadyForPickup() throws Exception {
        OrderDto response = mapper.readValue("""
                {"id":17,"paymentMethod":"CASH_ON_DELIVERY","status":"READY_FOR_PICKUP",
                 "items":[{"productId":10,"quantity":1,"unitPrice":100,"totalPrice":100}]}
                """, OrderDto.class);
        assertEquals(PaymentMethod.CASH_ON_DELIVERY, response.getPaymentMethod());
        assertEquals(OrderStatus.READY_FOR_PICKUP, response.getStatus());
        assertEquals(10L, response.getItems().get(0).getProductId());
    }

    @Test
    void readsDeliveredCashOnDeliveryOrdersForPurchaseVerification() throws Exception {
        OrderDto response = mapper.readValue("""
                {"id":18,"paymentMethod":"CASH_ON_DELIVERY","status":"DELIVERED",
                 "items":[{"productId":10}]}
                """, OrderDto.class);
        assertEquals(PaymentMethod.CASH_ON_DELIVERY, response.getPaymentMethod());
        assertEquals(OrderStatus.DELIVERED, response.getStatus());
    }

    @Test
    void readsHistoricalOnlinePaymentOrderMethods() throws Exception {
        for (String method : new String[]{"WALLET", "COD", "UPI", "GPAY", "PHONEPE", "PAYTM"}) {
            OrderDto response = mapper.readValue("{\"paymentMethod\":\"" + method + "\",\"status\":\"CANCELLED\"}", OrderDto.class);
            assertEquals(method, response.getPaymentMethod().name());
        }
    }

    @Test
    void returnedOrdersAndReturnMetadataDoNotBreakOtherPurchaseChecks() throws Exception {
        OrderDto response = mapper.readValue("""
                {"id":19,"paymentMethod":"WALLET","status":"RETURNED", "returnEligible":false,
                 "deliveredAt":"2026-10-20T10:00:00Z", "returnRequest":{"id":4,"status":"COMPLETED"},
                 "items":[{"productId":10}]}
                """, OrderDto.class);
        assertEquals(OrderStatus.RETURNED, response.getStatus());
        assertEquals(10L, response.getItems().get(0).getProductId());
    }
}
