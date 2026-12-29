package com.eshoppingzone.order.config;

import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FeignConfigTest {

    @Test void shipmentAuthorizationSignsOnlyOrderDeliveryCreationRoutes() {
        FeignConfig config = new FeignConfig();
        org.springframework.test.util.ReflectionTestUtils.setField(config, "deliveryProofSecret", "isolated-order-proof-secret-at-least-32-characters");
        RequestTemplate template = new RequestTemplate();
        template.method("POST").uri("/api/v1/delivery").body("{\"orderId\":100}");
        config.deliveryProofRequestInterceptor().apply(template);
        assertTrue(template.headers().containsKey(com.eshoppingzone.order.security.OrderDeliveryProof.HEADER));
        RequestTemplate unrelated = new RequestTemplate();
        unrelated.method("POST").uri("/api/v1/payments").body("{\"orderId\":100}");
        config.deliveryProofRequestInterceptor().apply(unrelated);
        assertFalse(unrelated.headers().containsKey(com.eshoppingzone.order.security.OrderDeliveryProof.HEADER));
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void relaysAuthorizationToProtectedDownstreamRequests() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer test-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        RequestTemplate template = new RequestTemplate();

        new FeignConfig().authorizationRequestInterceptor().apply(template);

        assertEquals(List.of("Bearer test-token"), List.copyOf(template.headers().get(HttpHeaders.AUTHORIZATION)));
    }

    @Test
    void doesNotReuseAuthorizationOutsideTheCurrentRequest() {
        RequestTemplate template = new RequestTemplate();

        new FeignConfig().authorizationRequestInterceptor().apply(template);

        assertFalse(template.headers().containsKey(HttpHeaders.AUTHORIZATION));
    }
}
