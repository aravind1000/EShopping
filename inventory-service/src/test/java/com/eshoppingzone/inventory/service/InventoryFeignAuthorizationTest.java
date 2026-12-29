package com.eshoppingzone.inventory.service;

import com.eshoppingzone.inventory.config.FeignConfig;
import feign.RequestTemplate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.junit.jupiter.api.Assertions.*;

class InventoryFeignAuthorizationTest {
    @AfterEach
    void clearRequest() { RequestContextHolder.resetRequestAttributes(); }

    @Test
    void ownerLookupPreservesAuthenticationForPrivateDraftStockInitialization() {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer isolated-test-token");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        var template = new RequestTemplate();
        new FeignConfig().authorizationRequestInterceptor().apply(template);
        assertTrue(template.headers().get("Authorization").contains("Bearer isolated-test-token"));
    }

    @Test
    void lookupWithoutIncomingRequestDoesNotInventCredentials() {
        var template = new RequestTemplate();
        new FeignConfig().authorizationRequestInterceptor().apply(template);
        assertFalse(template.headers().containsKey("Authorization"));
    }
}
