package com.eshoppingzone.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Objects;
import org.springframework.cloud.client.discovery.DiscoveryClient;

/** Checks the authority's current account state instead of trusting old JWT role/status claims. */
public final class ActiveAccountValidator {
    private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final ObjectMapper JSON = new ObjectMapper();
    private final URI accountUri;

    public ActiveAccountValidator(String authServiceUrl) {
        accountUri = URI.create(authServiceUrl.replaceAll("/+$", "") + "/api/v1/auth/me");
    }

    public ActiveAccountValidator(String authServiceUrl, DiscoveryClient discovery) {
        this(authorityUrl(authServiceUrl, discovery));
    }

    static String authorityUrl(String configured, DiscoveryClient discovery) {
        if (discovery != null && "http://localhost:8086".equals(configured)) {
            try {
                var instances = discovery.getInstances("auth-service");
                if (instances != null && !instances.isEmpty()) return instances.get(0).getUri().toString();
            } catch (RuntimeException ex) {
                // Local startup can continue while service discovery reconnects.
            }
        }
        return configured;
    }

    public void requireActive(String token, Long userId, String username, String role) {
        if (userId == null || username == null || role == null) throw rejected();
        try {
            HttpRequest request = HttpRequest.newBuilder(accountUri).timeout(Duration.ofSeconds(3))
                    .header("Authorization", "Bearer " + token).header("Accept", "application/json").GET().build();
            HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403 || response.statusCode() == 404) throw rejected();
            if (response.statusCode() != 200) throw unavailable();
            JsonNode account = JSON.readTree(response.body());
            if (account == null || !account.isObject()) throw unavailable();
            if (!account.path("id").isIntegralNumber() || account.path("id").asLong() != userId
                    || !Objects.equals(username, account.path("username").asText())
                    || !Objects.equals(role, account.path("role").asText())
                    || !account.path("enabled").asBoolean(false) || !"ACTIVE".equals(account.path("accountStatus").asText())) {
                throw rejected();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt(); throw unavailable();
        } catch (IOException | IllegalArgumentException ex) { throw unavailable(); }
    }

    private static AccountValidationException rejected() { return new AccountValidationException(401, "Your session is no longer valid. Please sign in again."); }
    private static AccountValidationException unavailable() { return new AccountValidationException(503, "Account verification is temporarily unavailable. Please retry."); }

    public static final class AccountValidationException extends RuntimeException {
        private final int status;
        public AccountValidationException(int status, String message) { super(message); this.status = status; }
        public int status() { return status; }
    }
}
