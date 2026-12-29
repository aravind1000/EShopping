package com.eshoppingzone.inventory.security;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Component
public class InventoryProofFilter extends OncePerRequestFilter {
    private static final Set<String> PATHS = Set.of("/api/v1/inventory/reserve", "/api/v1/inventory/confirm", "/api/v1/inventory/release");
    private final String secret;
    public InventoryProofFilter(@Value("${app.jwt.secret}") String secret) { this.secret = secret; }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !PATHS.contains(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        byte[] body = request.getInputStream().readNBytes(1_048_577);
        if (body.length > 1_048_576) { response.sendError(413, "Inventory request too large"); return; }
        if (!valid(request.getHeader("X-Inventory-Proof"), request.getRequestURI(), body)) {
            response.setStatus(403);
            response.setContentType("application/json");
            response.getWriter().write("{\"message\":\"Inventory operations require authorization from the order service\"}");
            return;
        }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public ServletInputStream getInputStream() {
                ByteArrayInputStream input = new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    @Override public int read() { return input.read(); }
                    @Override public boolean isFinished() { return input.available() == 0; }
                    @Override public boolean isReady() { return true; }
                    @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous request body"); }
                };
            }
            @Override public BufferedReader getReader() { return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8)); }
        }, response);
    }

    private boolean valid(String proof, String path, byte[] body) {
        try {
            if (proof == null || proof.length() > 100) return false;
            String[] parts = proof.split("\\.", -1);
            if (parts.length != 2) return false;
            long issued = Long.parseLong(parts[0]);
            long now = Instant.now().getEpochSecond();
            if (issued < now - 300 || issued > now + 30) return false;
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
            String message = parts[0] + "\nPOST\n" + path + "\n" + hash;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)), HexFormat.of().parseHex(parts[1]));
        } catch (Exception ex) { return false; }
    }
}
