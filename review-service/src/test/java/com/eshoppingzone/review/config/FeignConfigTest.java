package com.eshoppingzone.review.config;

import feign.RequestTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.junit.jupiter.api.Assertions.*;

class FeignConfigTest {
    @Test
    void forwardsAuthenticatedCustomerWhenVerifyingPurchase() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer customer-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            RequestTemplate template = new RequestTemplate();
            new FeignConfig().authorizationRequestInterceptor().apply(template);
            assertTrue(template.headers().get("Authorization").contains("Bearer customer-token"));
        } finally { RequestContextHolder.resetRequestAttributes(); }
    }
}
