package com.eshoppingzone.gateway;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"
})
class NotificationCorsTest {
    private static final String FRONTEND = "http://localhost:4200";
    private static final HttpServer upstream = createUpstream();

    @LocalServerPort private int gatewayPort;
    private WebTestClient browser;

    @BeforeEach void useActualGatewayHttpServer() {
        browser = WebTestClient.bindToServer().baseUrl("http://localhost:" + gatewayPort).build();
    }

    private static HttpServer createUpstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/notifications", exchange -> {
                String origin = exchange.getRequestHeaders().getFirst(HttpHeaders.ORIGIN);
                if (origin != null) {
                    exchange.getResponseHeaders().add(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin);
                    exchange.getResponseHeaders().add(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
                }
                exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, "application/json");
                byte[] body = "{\"content\":[],\"count\":0}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(exchange.getRequestURI().getPath().endsWith("unauthenticated") ? 401 : 200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @DynamicPropertySource
    static void routeToNotificationService(DynamicPropertyRegistry properties) {
        properties.add("spring.cloud.gateway.routes[0].id", () -> "notification-cors-test");
        properties.add("spring.cloud.gateway.routes[0].uri", () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
        properties.add("spring.cloud.gateway.routes[0].predicates[0]", () -> "Path=/api/v1/notifications/**");
    }

    @AfterAll static void stopUpstream() { upstream.stop(0); }

    @Test void inboxAndUnreadCountReturnExactlyOneBrowserOrigin() {
        for (String origin : new String[]{FRONTEND, "http://127.0.0.1:4200"}) {
            for (String path : new String[]{"my-notifications?page=0&size=15&sort=createdAt,desc&kind=ALL", "unread-count"}) {
                browser.get().uri("/api/v1/notifications/" + path)
                        .header(HttpHeaders.ORIGIN, origin).header(HttpHeaders.AUTHORIZATION, "Bearer test")
                        .exchange().expectStatus().isOk()
                        .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, origin)
                        .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true")
                        .expectBody().jsonPath("$.count").isEqualTo(0);
            }
        }
    }

    @Test void authenticatedGetAndPatchPreflightsAllowTheFrontend() {
        for (String method : new String[]{"GET", "PATCH"}) {
            browser.options().uri("/api/v1/notifications/read-all")
                    .header(HttpHeaders.ORIGIN, FRONTEND)
                    .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method)
                    .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type")
                    .exchange().expectStatus().isOk()
                    .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                    .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
        }
    }

    @Test void markingReadHasOneOriginHeaderToo() {
        browser.method(HttpMethod.PATCH).uri("/api/v1/notifications/12/read")
                .header(HttpHeaders.ORIGIN, FRONTEND).header(HttpHeaders.AUTHORIZATION, "Bearer test")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND)
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true");
    }

    @Test void authenticationErrorsRemainReadableByTheFrontend() {
        browser.get().uri("/api/v1/notifications/unauthenticated").header(HttpHeaders.ORIGIN, FRONTEND)
                .exchange().expectStatus().isUnauthorized()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, FRONTEND);
    }

    @Test void otherOriginsAreRejected() {
        browser.options().uri("/api/v1/notifications/my-notifications")
                .header(HttpHeaders.ORIGIN, "http://untrusted.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }
}
