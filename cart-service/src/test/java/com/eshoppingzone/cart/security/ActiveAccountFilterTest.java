package com.eshoppingzone.cart.security;

import com.eshoppingzone.cart.enums.UserRole;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ActiveAccountFilterTest {
    private HttpServer authority;
    private JwtAuthenticationFilter filter;
    private String body;
    private int status;
    @BeforeEach void configure() throws Exception {
        SecurityContextHolder.clearContext(); status = 200;
        body = "{\"id\":7,\"username\":\"shopper\",\"role\":\"CUSTOMER\",\"enabled\":true,\"accountStatus\":\"ACTIVE\"}";
        authority = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        authority.createContext("/api/v1/auth/me", e -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8); e.sendResponseHeaders(status, bytes.length);
            e.getResponseBody().write(bytes); e.close();
        }); authority.start();
        JwtUtils jwt = mock(JwtUtils.class);
        when(jwt.validateToken("signed")).thenReturn(true); when(jwt.extractUserId("signed")).thenReturn(7L);
        when(jwt.extractUsername("signed")).thenReturn("shopper"); when(jwt.extractRole("signed")).thenReturn(UserRole.CUSTOMER);
        filter = new JwtAuthenticationFilter(jwt);
        ReflectionTestUtils.setField(filter, "authServiceUrl", "http://127.0.0.1:" + authority.getAddress().getPort());
    }
    @AfterEach void stop() { authority.stop(0); SecurityContextHolder.clearContext(); }
    @Test void validActiveSessionReachesExistingControllerWithSamePrincipal() throws Exception {
        var chain = new MockFilterChain(); filter.doFilter(request(), new MockHttpServletResponse(), chain);
        assertNotNull(chain.getRequest()); assertEquals(7L, ((UserPrincipal) SecurityContextHolder.getContext().getAuthentication().getPrincipal()).getUserId());
    }
    @Test void disabledAccountNeverReachesCartController() throws Exception {
        body = body.replace("true", "false"); var response = new MockHttpServletResponse(); var chain = new MockFilterChain();
        filter.doFilter(request(), response, chain); assertEquals(401, response.getStatus());
        assertNull(chain.getRequest()); assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
    @Test void unavailableAuthorityPreservesRetryable503AndDoesNotGrantAccess() throws Exception {
        status = 500; var response = new MockHttpServletResponse(); var chain = new MockFilterChain();
        filter.doFilter(request(), response, chain); assertEquals(503, response.getStatus()); assertNull(chain.getRequest());
    }
    @Test void expiredTokenReturns401SoClientCanRefreshInsteadOfReceivingForbidden() throws Exception {
        var request = new MockHttpServletRequest("GET", "/api/v1/cart");
        request.addHeader("Authorization", "Bearer expired");
        var response = new MockHttpServletResponse(); var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertEquals(401, response.getStatus()); assertNull(chain.getRequest());
    }
    private MockHttpServletRequest request() {
        var request = new MockHttpServletRequest("GET", "/api/v1/cart"); request.addHeader("Authorization", "Bearer signed"); return request;
    }
}
