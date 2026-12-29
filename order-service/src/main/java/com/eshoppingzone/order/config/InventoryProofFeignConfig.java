package com.eshoppingzone.order.config;

import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;

@Configuration
public class InventoryProofFeignConfig {
    @Bean
    public RequestInterceptor inventoryProofRequestInterceptor(@Value("${app.jwt.secret}") String secret) {
        Set<String> paths = Set.of("/api/v1/inventory/reserve", "/api/v1/inventory/confirm", "/api/v1/inventory/release");
        return template -> {
            if ("POST".equals(template.method()) && paths.contains(template.path())) {
                try {
                    String timestamp = Long.toString(Instant.now().getEpochSecond());
                    byte[] body = template.body() == null ? new byte[0] : template.body();
                    String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
                    String message = timestamp + "\nPOST\n" + template.path() + "\n" + hash;
                    Mac mac = Mac.getInstance("HmacSHA256");
                    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
                    template.removeHeader("X-Inventory-Proof");
                    template.header("X-Inventory-Proof", timestamp + "." + HexFormat.of().formatHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8))));
                } catch (Exception ex) { throw new IllegalStateException("Unable to authorize inventory operation", ex); }
            }
        };
    }
}
