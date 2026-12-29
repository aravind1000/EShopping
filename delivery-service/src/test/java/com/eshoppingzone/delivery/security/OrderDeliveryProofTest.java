package com.eshoppingzone.delivery.security;

import com.eshoppingzone.delivery.dto.DeliveryCreateRequest;
import com.eshoppingzone.delivery.enums.PaymentMethod;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class OrderDeliveryProofTest {
    @Test void proofBindsOwnershipAmountAndAddressAndRejectsReplayOnAnotherRouteOrAfterExpiry() {
        String secret="isolated-proof-secret-of-at-least-32-characters";
        Instant now=Instant.now();
        var request=DeliveryCreateRequest.builder().orderId(10L).customerId(5L).merchantId(8L).grossAmount(new BigDecimal("410.00"))
                .paymentMethod(PaymentMethod.COD).shippingAddressSnapshot("Actual address").build();
        byte[] json="{\"shippingAddressSnapshot\":\"Actual address\",\"grossAmount\":410,\"merchantId\":8,\"orderId\":10,\"customerId\":5,\"paymentMethod\":\"COD\"}".getBytes(StandardCharsets.UTF_8);
        String proof=OrderDeliveryProof.issue(secret,"/api/v1/delivery",json,now);
        assertTrue(OrderDeliveryProof.valid(secret,proof,"/api/v1/delivery",request,now));
        assertFalse(OrderDeliveryProof.valid(secret,proof,"/api/v1/delivery/order/10/return",request,now));
        assertFalse(OrderDeliveryProof.valid(secret,proof,"/api/v1/delivery",request,now.plusSeconds(91)));
        request.setMerchantId(99L);
        assertFalse(OrderDeliveryProof.valid(secret,proof,"/api/v1/delivery",request,now));
        request.setMerchantId(8L);request.setGrossAmount(new BigDecimal("1.00"));
        assertFalse(OrderDeliveryProof.valid(secret,proof,"/api/v1/delivery",request,now));
    }
}
