package com.eshoppingzone.auth.security;

import com.eshoppingzone.auth.entity.User;
import com.eshoppingzone.auth.enums.AccountStatus;
import com.eshoppingzone.auth.enums.UserRole;
import com.eshoppingzone.auth.repository.UserRepository;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {
    private JwtUtils jwt;
    private UserRepository repository;
    private User user;

    @BeforeEach void setUp() {
        jwt = new JwtUtils();
        ReflectionTestUtils.setField(jwt, "jwtSecret", java.util.UUID.randomUUID().toString());
        ReflectionTestUtils.setField(jwt, "jwtExpirationMs", 60000L);
        ReflectionTestUtils.setField(jwt, "refreshExpirationMs", 60000L);
        repository = mock(UserRepository.class);
        user = User.builder().id(7L).username("operator").email("operator@example.invalid").role(UserRole.ADMIN).build();
    }
    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    private void authenticate(String token) throws Exception {
        when(repository.findById(7L)).thenReturn(Optional.ofNullable(user));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        FilterChain chain = mock(FilterChain.class);
        new JwtAuthenticationFilter(jwt, repository).doFilter(request, new MockHttpServletResponse(), chain);
        verify(chain).doFilter(any(), any());
    }
    private String accessToken() { return jwt.generateAccessToken(7L, "operator", "operator@example.invalid", UserRole.ADMIN, 0L); }

    @Test void activeUnchangedAccountAuthenticates() throws Exception {
        authenticate(accessToken());
        assertEquals(UserRole.ADMIN, SecurityUtils.getCurrentUserRole());
    }
    @Test void disabledAccountCannotUsePreviouslyIssuedAccessToken() throws Exception {
        String token = accessToken(); user.setEnabled(false); authenticate(token);
        assertFalse(SecurityUtils.isAuthenticated());
    }
    @Test void suspendedAccountCannotUsePreviouslyIssuedAccessToken() throws Exception {
        String token = accessToken(); user.setAccountStatus(AccountStatus.SUSPENDED); authenticate(token);
        assertFalse(SecurityUtils.isAuthenticated());
    }
    @Test void demotedAccountCannotUseAdministratorToken() throws Exception {
        String token = accessToken(); user.setRole(UserRole.CUSTOMER); authenticate(token);
        assertFalse(SecurityUtils.isAuthenticated());
    }
    @Test void logoutOrPasswordChangeRevokesExistingAccessTokens() throws Exception {
        String token = accessToken(); user.setTokenVersion(1L); authenticate(token);
        assertFalse(SecurityUtils.isAuthenticated());
    }
    @Test void deletedAccountCannotAuthenticate() throws Exception {
        String token = accessToken(); user = null; authenticate(token);
        assertFalse(SecurityUtils.isAuthenticated());
    }
    @Test void rotatedRefreshTokensAreAlwaysDifferent() {
        assertNotEquals(jwt.generateRefreshToken(7L, "operator"), jwt.generateRefreshToken(7L, "operator"));
    }
}
