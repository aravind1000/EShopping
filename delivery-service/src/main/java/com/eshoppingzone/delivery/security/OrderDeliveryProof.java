package com.eshoppingzone.delivery.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/** Order-service authorization bound to every shipment snapshot field and its destination. */
public final class OrderDeliveryProof {
    public static final String HEADER = "X-Order-Delivery-Proof";
    private static final ObjectMapper JSON = new ObjectMapper();
    private OrderDeliveryProof() {}
    public static String issue(String secret, String path, Object body, Instant now) {
        long issued = now.getEpochSecond();
        return issued + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(secret, path, body, issued));
    }
    public static boolean valid(String secret, String proof, String path, Object body, Instant now) {
        if (proof == null || proof.length() > 150) return false;
        try {
            String[] parts = proof.split("\\.", -1);
            if (parts.length != 2) return false;
            long issued = Long.parseLong(parts[0]);
            long age = now.getEpochSecond() - issued;
            return age >= -10 && age <= 90 && MessageDigest.isEqual(sign(secret, path, body, issued), Base64.getUrlDecoder().decode(parts[1]));
        } catch (RuntimeException ex) { return false; }
    }
    private static byte[] sign(String secret, String path, Object body, long issued) {
        if (secret == null || secret.length() < 32 || body == null || path == null) throw new IllegalArgumentException("Missing shipment authorization context");
        try {
            JsonNode tree = body instanceof byte[] bytes ? JSON.readTree(bytes) : JSON.valueToTree(body);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(("order-delivery:v1|" + issued + "|" + path + "|" + canonical(tree)).getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException | java.io.IOException ex) { throw new IllegalStateException("Shipment authorization unavailable", ex); }
    }
    private static String canonical(JsonNode node) {
        if (node.isObject()) {
            TreeMap<String, String> values = new TreeMap<>();
            node.fields().forEachRemaining(entry -> { if (!entry.getValue().isNull()) values.put(entry.getKey(), canonical(entry.getValue())); });
            return values.entrySet().stream().map(entry -> JSON.valueToTree(entry.getKey()).toString() + ":" + entry.getValue()).collect(java.util.stream.Collectors.joining(",", "{", "}"));
        }
        if (node.isArray()) {
            List<String> values = new ArrayList<>(); node.forEach(value -> values.add(canonical(value)));
            return String.join(",", values).transform(value -> "[" + value + "]");
        }
        return node.isNumber() ? node.decimalValue().stripTrailingZeros().toPlainString() : node.toString();
    }
}

