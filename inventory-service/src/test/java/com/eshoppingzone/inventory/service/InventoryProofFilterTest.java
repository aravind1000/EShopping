package com.eshoppingzone.inventory.service;

import com.eshoppingzone.inventory.security.InventoryProofFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static org.junit.jupiter.api.Assertions.*;

class InventoryProofFilterTest {
    private final String secret = "test-inventory-signing-key";
    private final byte[] body = "{\"orderId\":1,\"items\":[{\"productId\":2,\"quantity\":1}]}".getBytes(StandardCharsets.UTF_8);
    @Test void rejectsMissingOrTamperedProofBeforeStockMutation() throws Exception {
        var request = request();
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        new InventoryProofFilter(secret).doFilter(request, response, chain);
        assertEquals(403, response.getStatus());
        assertNull(chain.getRequest());
        request = request();
        request.addHeader("X-Inventory-Proof", proof(Instant.now().getEpochSecond(), body));
        request.setContent("{\"orderId\":999}".getBytes(StandardCharsets.UTF_8));
        response = new MockHttpServletResponse();
        new InventoryProofFilter(secret).doFilter(request, response, new MockFilterChain());
        assertEquals(403, response.getStatus());
    }
    @Test void acceptsBoundBodyAndPreservesItForControllerButRejectsExpiredProof() throws Exception {
        var request = request();
        request.addHeader("X-Inventory-Proof", proof(Instant.now().getEpochSecond(), body));
        var chain = new MockFilterChain();
        new InventoryProofFilter(secret).doFilter(request, new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest());
        assertArrayEquals(body, chain.getRequest().getInputStream().readAllBytes());
        request = request();
        request.addHeader("X-Inventory-Proof", proof(Instant.now().minusSeconds(600).getEpochSecond(), body));
        var response = new MockHttpServletResponse();
        new InventoryProofFilter(secret).doFilter(request, response, new MockFilterChain());
        assertEquals(403, response.getStatus());
    }
    private MockHttpServletRequest request() {
        var request = new MockHttpServletRequest("POST", "/api/v1/inventory/confirm"); request.setContent(body); return request;
    }
    private String proof(long timestamp, byte[] data) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        Mac mac = Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return timestamp + "." + HexFormat.of().formatHex(mac.doFinal((timestamp + "\nPOST\n/api/v1/inventory/confirm\n" + hash).getBytes(StandardCharsets.UTF_8)));
    }
}
