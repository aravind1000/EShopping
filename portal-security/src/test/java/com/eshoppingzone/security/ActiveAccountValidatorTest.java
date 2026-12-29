package com.eshoppingzone.security;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import java.util.List;

class ActiveAccountValidatorTest {
    private HttpServer server;
    private String response;
    private int status;
    private String seenAuthorization;
    private ActiveAccountValidator validator;
    @BeforeEach void startAuthority() throws Exception {
        status = 200;
        response = "{\"id\":7,\"username\":\"customer\",\"role\":\"CUSTOMER\",\"enabled\":true,\"accountStatus\":\"ACTIVE\"}";
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/auth/me", exchange -> {
            seenAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length); exchange.getResponseBody().write(body); exchange.close();
        });
        server.start();
        validator = new ActiveAccountValidator("http://127.0.0.1:" + server.getAddress().getPort());
    }
    @AfterEach void stopAuthority() { server.stop(0); }
    @Test void activeMatchingAccountAuthenticatesWithoutChangingItsToken() {
        assertDoesNotThrow(() -> validator.requireActive("existing-token", 7L, "customer", "CUSTOMER"));
        assertEquals("Bearer existing-token", seenAuthorization);
    }
    @Test void disabledOrChangedIdentityCannotReuseOldClaims() {
        for (String body : new String[]{response.replace("true", "false"), response.replace("ACTIVE", "SUSPENDED"),
                response.replace("CUSTOMER", "ADMIN"), response.replace("\"id\":7", "\"id\":9"), response.replace("customer", "another")}) {
            response = body;
            var ex = assertThrows(ActiveAccountValidator.AccountValidationException.class, () -> validator.requireActive("old", 7L, "customer", "CUSTOMER"));
            assertEquals(401, ex.status());
        }
    }
    @Test void expiredRevokedAndDeletedSessionsAreRejected() {
        for (int code : new int[]{401, 403, 404}) {
            status = code;
            assertEquals(401, assertThrows(ActiveAccountValidator.AccountValidationException.class,
                    () -> validator.requireActive("old", 7L, "customer", "CUSTOMER")).status());
        }
    }
    @Test void authorityFailureCannotGrantAccessOrBeMistakenForBadPassword() {
        status = 500;
        assertEquals(503, assertThrows(ActiveAccountValidator.AccountValidationException.class,
                () -> validator.requireActive("valid", 7L, "customer", "CUSTOMER")).status());
        status = 200; response = "not-json";
        assertEquals(503, assertThrows(ActiveAccountValidator.AccountValidationException.class,
                () -> validator.requireActive("valid", 7L, "customer", "CUSTOMER")).status());
        response = "null";
        assertEquals(503, assertThrows(ActiveAccountValidator.AccountValidationException.class,
                () -> validator.requireActive("valid", 7L, "customer", "CUSTOMER")).status());
    }
    @Test void existingDiscoveryResolvesContainerAddressAndExplicitOverridesRemainAuthoritative() {
        DiscoveryClient discovery = new DiscoveryClient() {
            public String description() { return "isolated discovery"; }
            public List<String> getServices() { return List.of("auth-service"); }
            public List<ServiceInstance> getInstances(String service) {
                assertEquals("auth-service", service);
                return List.of(new DefaultServiceInstance("auth-1", service, "auth-service", 8086, false));
            }
        };
        assertEquals("http://auth-service:8086", ActiveAccountValidator.authorityUrl("http://localhost:8086", discovery));
        assertEquals("https://configured.example", ActiveAccountValidator.authorityUrl("https://configured.example", discovery));
        assertEquals("http://localhost:8086", ActiveAccountValidator.authorityUrl("http://localhost:8086", null));
    }
}
