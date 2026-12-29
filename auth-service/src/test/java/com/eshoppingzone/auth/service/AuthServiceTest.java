package com.eshoppingzone.auth.service;

import com.eshoppingzone.auth.entity.PasswordResetToken;
import com.eshoppingzone.auth.entity.User;
import com.eshoppingzone.auth.event.AuthEventPublisher;
import com.eshoppingzone.auth.repository.PasswordResetTokenRepository;
import com.eshoppingzone.auth.repository.RefreshTokenRepository;
import com.eshoppingzone.auth.repository.UserRepository;
import com.eshoppingzone.auth.service.impl.AuthServiceImpl;
import com.eshoppingzone.auth.dto.*;
import com.eshoppingzone.auth.enums.AccountStatus;
import com.eshoppingzone.auth.enums.UserRole;
import com.eshoppingzone.auth.exception.BadRequestException;
import com.eshoppingzone.auth.exception.ConflictException;
import com.eshoppingzone.auth.exception.UnauthorizedException;
import com.eshoppingzone.auth.security.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import com.eshoppingzone.auth.event.UserRegisteredEvent;
import com.eshoppingzone.auth.event.UserAccountStatusChangedEvent;
import com.eshoppingzone.auth.security.UserPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private JwtUtils jwtUtils;

    @Mock
    private AuthEventPublisher eventPublisher;

    @Mock
    private ProductCategoryClient productCategoryClient;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository,
                refreshTokenRepository,
                passwordResetTokenRepository,
                passwordEncoder,
                jwtUtils,
                eventPublisher,
                productCategoryClient
        );
        ReflectionTestUtils.setField(authService, "resetExpirationMinutes", 15L);
        ReflectionTestUtils.setField(authService, "resetBaseUrl", "http://localhost:3000/reset-password");
    }

    @Test
    @DisplayName("Register new user successfully")
    void register_Success() {
        RegisterRequest request = RegisterRequest.builder()
                .username("john_doe")
                .email("john@example.com")
                .password("Password@123")
                .role(UserRole.CUSTOMER)
                .build();

        when(userRepository.existsByUsername("john_doe")).thenReturn(false);
        when(userRepository.existsByEmail("john@example.com")).thenReturn(false);
        when(passwordEncoder.encode("Password@123")).thenReturn("encodedPassword");

        User savedUser = User.builder()
                .id(1L)
                .username("john_doe")
                .email("john@example.com")
                .password("encodedPassword")
                .role(UserRole.CUSTOMER)
                .enabled(true)
                .accountStatus(AccountStatus.ACTIVE)
                .build();

        when(userRepository.save(any(User.class))).thenReturn(savedUser);

        UserDto result = authService.register(request);

        assertNotNull(result);
        assertEquals(1L, result.getId());
        assertEquals("john_doe", result.getUsername());
        verify(eventPublisher, times(1)).publishUserRegistered(any());
    }

    @Test
    @DisplayName("Register duplicate username throws ConflictException")
    void register_DuplicateUsername_ThrowsConflict() {
        RegisterRequest request = RegisterRequest.builder()
                .username("john_doe")
                .email("john@example.com")
                .password("Password@123")
                .role(UserRole.CUSTOMER)
                .build();

        when(userRepository.existsByUsername("john_doe")).thenReturn(true);

        assertThrows(ConflictException.class, () -> authService.register(request));
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Login with valid credentials returns AuthResponse")
    void login_Success() {
        LoginRequest request = LoginRequest.builder()
                .usernameOrEmail("john_doe")
                .password("Password@123")
                .build();

        User user = User.builder()
                .id(1L)
                .username("john_doe")
                .email("john@example.com")
                .password("encodedPassword")
                .role(UserRole.CUSTOMER)
                .enabled(true)
                .accountStatus(AccountStatus.ACTIVE)
                .build();

        when(userRepository.findByUsernameOrEmail("john_doe")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("Password@123", "encodedPassword")).thenReturn(true);
        when(jwtUtils.generateAccessToken(1L, "john_doe", "john@example.com", UserRole.CUSTOMER, 0L)).thenReturn("jwt.access.token");
        when(jwtUtils.generateRefreshToken(1L, "john_doe")).thenReturn("jwt.refresh.token");

        AuthResponse response = authService.login(request);

        assertNotNull(response);
        assertEquals("jwt.access.token", response.getAccessToken());
        assertEquals("jwt.refresh.token", response.getRefreshToken());
        assertEquals(1L, response.getUserId());
    }

    @Test
    @DisplayName("Forgot password with existing email publishes event without revealing sensitive data")
    void forgotPassword_ExistingEmail_PublishesEvent() {
        ForgotPasswordRequest request = ForgotPasswordRequest.builder()
                .email("john@example.com")
                .build();

        User user = User.builder()
                .id(1L)
                .username("john_doe")
                .email("john@example.com")
                .build();

        when(userRepository.findByEmail("john@example.com")).thenReturn(Optional.of(user));

        authService.forgotPassword(request);

        verify(passwordResetTokenRepository, times(1)).invalidateAllUserTokens(1L);
        verify(passwordResetTokenRepository, times(1)).save(any(PasswordResetToken.class));
        verify(eventPublisher, times(1)).publishPasswordResetRequested(any());
    }

    @Test
    @DisplayName("Forgot password with non-existent email returns silently (Anti-Enumeration)")
    void forgotPassword_NonExistentEmail_SilentSuccess() {
        ForgotPasswordRequest request = ForgotPasswordRequest.builder()
                .email("unknown@example.com")
                .build();

        when(userRepository.findByEmail("unknown@example.com")).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> authService.forgotPassword(request));
        verify(passwordResetTokenRepository, never()).save(any());
        verify(eventPublisher, never()).publishPasswordResetRequested(any());
    }

    @Test
    @DisplayName("Reset password with valid token updates password and revokes tokens")
    void resetPassword_ValidToken_Success() throws Exception {
        String rawToken = "my_secure_random_token_12345678";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String tokenHash = HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .token(rawToken)
                .newPassword("NewPassword@123")
                .build();

        PasswordResetToken resetToken = PasswordResetToken.builder()
                .id(10L)
                .userId(1L)
                .tokenHash(tokenHash)
                .expiresAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                .used(false)
                .build();

        User user = User.builder()
                .id(1L)
                .username("john_doe")
                .email("john@example.com")
                .password("oldEncodedPassword")
                .build();

        when(passwordResetTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(resetToken));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("NewPassword@123")).thenReturn("newEncodedPassword");

        authService.resetPassword(request);

        assertTrue(resetToken.isUsed());
        assertNotNull(resetToken.getUsedAt());
        assertEquals("newEncodedPassword", user.getPassword());
        verify(refreshTokenRepository, times(1)).revokeAllUserTokens(1L);
        verify(eventPublisher, times(1)).publishPasswordResetCompleted(any());
    }

    @Test
    @DisplayName("Reset password with expired token throws BadRequestException")
    void resetPassword_ExpiredToken_ThrowsBadRequest() throws Exception {
        String rawToken = "expired_token";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String tokenHash = HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .token(rawToken)
                .newPassword("NewPassword@123")
                .build();

        PasswordResetToken resetToken = PasswordResetToken.builder()
                .id(10L)
                .userId(1L)
                .tokenHash(tokenHash)
                .expiresAt(Instant.now().minus(5, ChronoUnit.MINUTES)) // Expired
                .used(false)
                .build();

        when(passwordResetTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(resetToken));

        assertThrows(BadRequestException.class, () -> authService.resetPassword(request));
    }

    @Test
    @DisplayName("Reset password with already used token throws BadRequestException")
    void resetPassword_UsedToken_ThrowsBadRequest() throws Exception {
        String rawToken = "used_token";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        String tokenHash = HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));

        ResetPasswordRequest request = ResetPasswordRequest.builder()
                .token(rawToken)
                .newPassword("NewPassword@123")
                .build();

        PasswordResetToken resetToken = PasswordResetToken.builder()
                .id(10L)
                .userId(1L)
                .tokenHash(tokenHash)
                .expiresAt(Instant.now().plus(10, ChronoUnit.MINUTES))
                .used(true) // Already used
                .build();

        when(passwordResetTokenRepository.findByTokenHash(tokenHash)).thenReturn(Optional.of(resetToken));

        assertThrows(BadRequestException.class, () -> authService.resetPassword(request));
    }
    @AfterEach void clearSecurity() { SecurityContextHolder.clearContext(); if (TransactionSynchronizationManager.isSynchronizationActive()) TransactionSynchronizationManager.clearSynchronization(); }
    private void authenticate(UserRole role) {
        UserPrincipal principal = UserPrincipal.builder().userId(99L).username("operator").role(role).enabled(true).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }
    @Test void publicRegistrationRejectsAdministratorRole() {
        assertThrows(BadRequestException.class, () -> authService.register(RegisterRequest.builder().role(UserRole.ADMIN).build()));
        verifyNoInteractions(userRepository, eventPublisher);
    }
    @Test void administratorCannotUseLegacyMasterPasswords() {
        User user = User.builder().id(7L).username("admin").role(UserRole.ADMIN).password("differentHash").enabled(true).accountStatus(AccountStatus.ACTIVE).build();
        when(userRepository.findByUsernameOrEmail("admin")).thenReturn(Optional.of(user));
        for (String password : List.of("admin", "admin123", "Password@123")) {
            assertThrows(UnauthorizedException.class, () -> authService.login(LoginRequest.builder().usernameOrEmail("admin").password(password).build()));
        }
        verifyNoInteractions(jwtUtils, refreshTokenRepository);
    }
    @Test void unverifiedSocialProfileCannotIssueTokensOrReactivateUsers() {
        assertThrows(BadRequestException.class, () -> authService.socialLogin(SocialLoginRequest.builder().email("admin@example.invalid").role(UserRole.ADMIN).build()));
        verifyNoInteractions(userRepository, jwtUtils, refreshTokenRepository);
    }
    @Test void customerCannotManageUsersOrCreatePrivilegedAccounts() {
        authenticate(UserRole.CUSTOMER);
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.getAllUsers());
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.getUsersByRole(UserRole.MERCHANT));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.adminCreateUser(RegisterRequest.builder().role(UserRole.ADMIN).build()));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.updateUserRole(7L, UserRole.ADMIN));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.updateUserStatus(7L, AccountStatus.ACTIVE, true));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.deleteUser(7L));
        verifyNoInteractions(userRepository);
    }
    @Test void adminDirectoryIncludesPendingAndDisabledUsersWhileCourierDirectoryExcludesThem() {
        authenticate(UserRole.ADMIN);
        User pending = User.builder().id(7L).role(UserRole.DELIVERY_AGENT).enabled(false).accountStatus(AccountStatus.PENDING_APPROVAL).build();
        User active = User.builder().id(8L).role(UserRole.DELIVERY_AGENT).enabled(true).accountStatus(AccountStatus.ACTIVE).build();
        User suspended = User.builder().id(9L).role(UserRole.DELIVERY_AGENT).enabled(true).accountStatus(AccountStatus.SUSPENDED).build();
        when(userRepository.findByRole(UserRole.DELIVERY_AGENT)).thenReturn(List.of(pending, active));
        when(userRepository.findByRoleAndEnabledTrue(UserRole.DELIVERY_AGENT)).thenReturn(List.of(active, suspended));
        assertEquals(2, authService.getUsersByRole(UserRole.DELIVERY_AGENT).size());
        assertEquals(List.of(8L), authService.getDeliveryAgents().stream().map(UserDto::getId).toList());
    }
    @Test void administratorCreatedPartnerIsActiveAndRegistrationEventUsesSavedIdentityAfterCommit() {
        authenticate(UserRole.ADMIN);
        when(productCategoryClient.getCategoryName(1L)).thenReturn("Electronics");
        RegisterRequest request = RegisterRequest.builder().username("new_merchant").email("new@example.invalid").password("Example@123").role(UserRole.MERCHANT).assignedCategoryId(1L).assignedCategoryName("Electronics").build();
        when(userRepository.save(any())).thenAnswer(invocation -> { User user = invocation.getArgument(0); user.setId(77L); return user; });
        when(userRepository.findByRoleAndEnabledTrue(UserRole.ADMIN)).thenReturn(List.of(User.builder().id(99L).build()));
        TransactionSynchronizationManager.initSynchronization();
        UserDto result = authService.adminCreateUser(request);
        assertTrue(result.getEnabled()); assertEquals(AccountStatus.ACTIVE, result.getAccountStatus()); assertEquals(77L, result.getId());
        verifyNoInteractions(eventPublisher);
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
        ArgumentCaptor<UserRegisteredEvent> event = ArgumentCaptor.forClass(UserRegisteredEvent.class); verify(eventPublisher).publishUserRegistered(event.capture());
        assertEquals(77L, event.getValue().getUserId()); assertEquals(List.of(99L), event.getValue().getAdminIds()); assertTrue(event.getValue().isEnabled());
    }
    @Test void approvalPublishesOnceAfterCommitAndNoOpStatusDoesNotPublishAgain() {
        authenticate(UserRole.ADMIN);
        User user = User.builder().id(7L).username("partner").email("partner@example.invalid").role(UserRole.MERCHANT).assignedCategoryId(1L).enabled(false).accountStatus(AccountStatus.PENDING_APPROVAL).build();
        when(productCategoryClient.getCategoryName(1L)).thenReturn("Electronics");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user)); when(userRepository.save(user)).thenReturn(user);
        TransactionSynchronizationManager.initSynchronization();
        authService.updateUserStatus(7L, AccountStatus.ACTIVE, true);
        verifyNoInteractions(eventPublisher);
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCommit());
        ArgumentCaptor<UserAccountStatusChangedEvent> event = ArgumentCaptor.forClass(UserAccountStatusChangedEvent.class); verify(eventPublisher).publishUserAccountStatusChanged(event.capture());
        assertEquals(7L,event.getValue().getUserId()); assertTrue(event.getValue().isEnabled()); assertEquals(AccountStatus.ACTIVE,event.getValue().getAccountStatus());
        TransactionSynchronizationManager.clearSynchronization();
        authService.updateUserStatus(7L, AccountStatus.ACTIVE, true);
        verify(eventPublisher,times(1)).publishUserAccountStatusChanged(any());
    }
    @Test void administratorCannotDeleteDeactivateOrDemoteOwnAccount() {
        authenticate(UserRole.ADMIN);
        assertThrows(BadRequestException.class, () -> authService.deleteUser(99L));
        assertThrows(BadRequestException.class, () -> authService.updateUserRole(99L, UserRole.CUSTOMER));
        assertThrows(BadRequestException.class, () -> authService.updateUserStatus(99L, AccountStatus.DEACTIVATED, false));
        verifyNoInteractions(userRepository);
    }


    @Test void courierAvailabilityRecipientsContainOnlyActiveCourierIds(){
        authenticate(UserRole.MERCHANT);
        when(userRepository.findByRoleAndEnabledTrue(UserRole.DELIVERY_AGENT)).thenReturn(List.of(
            User.builder().id(4L).role(UserRole.DELIVERY_AGENT).enabled(true).accountStatus(AccountStatus.ACTIVE).build(),
            User.builder().id(5L).role(UserRole.DELIVERY_AGENT).enabled(true).accountStatus(AccountStatus.SUSPENDED).build()));
        assertEquals(List.of(4L),authService.getActiveDeliveryAgentIds());
    }
    @Test void customerCannotQueryCourierAvailabilityRecipients(){
        authenticate(UserRole.CUSTOMER);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->authService.getActiveDeliveryAgentIds());
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->authService.getDeliveryAgents());
        verifyNoInteractions(userRepository);
    }

    @Test void merchantRoleAndCategoryChangeAreSavedAtomicallyUsingCanonicalCategoryName() {
        authenticate(UserRole.ADMIN);
        User user = User.builder().id(7L).role(UserRole.CUSTOMER).build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(productCategoryClient.getCategoryName(2L)).thenReturn("Books");
        when(userRepository.save(user)).thenReturn(user);
        UserDto updated = authService.updateUserAccount(7L, UpdateUserRequest.builder().role(UserRole.MERCHANT).assignedCategoryId(2L).assignedCategoryName("Forged name").accountStatus(AccountStatus.ACTIVE).enabled(true).build());
        assertEquals(UserRole.MERCHANT, updated.getRole());
        assertEquals("Books", updated.getAssignedCategoryName());
        assertEquals(1, user.getTokenVersion());
        verify(userRepository, times(1)).save(user);
        verify(refreshTokenRepository).revokeAllUserTokens(7L);
    }

    @Test void failedMerchantCategoryValidationDoesNotMutateAccount() {
        authenticate(UserRole.ADMIN);
        User user = User.builder().id(7L).role(UserRole.CUSTOMER).build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(productCategoryClient.getCategoryName(99L)).thenThrow(new BadRequestException("Missing category"));
        assertThrows(BadRequestException.class, () -> authService.updateUserAccount(7L, UpdateUserRequest.builder().role(UserRole.MERCHANT).assignedCategoryId(99L).accountStatus(AccountStatus.ACTIVE).enabled(true).build()));
        assertEquals(UserRole.CUSTOMER, user.getRole());
        assertNull(user.getAssignedCategoryId());
        verify(userRepository, never()).save(any());
        verifyNoInteractions(refreshTokenRepository);
    }

    @Test void changingAwayFromMerchantClearsCategoryAndRevokesSessions() {
        authenticate(UserRole.ADMIN);
        User user = User.builder().id(7L).role(UserRole.MERCHANT).assignedCategoryId(2L).assignedCategoryName("Books").build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);
        authService.updateUserRole(7L, UserRole.CUSTOMER);
        assertNull(user.getAssignedCategoryId()); assertNull(user.getAssignedCategoryName());
        assertEquals(1, user.getTokenVersion());
        verifyNoInteractions(productCategoryClient);
    }

    @Test void contradictoryAccountStateIsRejectedWithoutSaving() {
        authenticate(UserRole.ADMIN);
        when(userRepository.findById(7L)).thenReturn(Optional.of(User.builder().id(7L).role(UserRole.CUSTOMER).build()));
        assertThrows(BadRequestException.class, () -> authService.updateUserStatus(7L, AccountStatus.SUSPENDED, true));
        verify(userRepository, never()).save(any());
    }

    @Test void inactiveOperatorCannotRemoveLastActiveAdministratorUsingStalePrincipal() {
        authenticate(UserRole.ADMIN);
        User lastAdmin = User.builder().id(7L).role(UserRole.ADMIN).build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(lastAdmin));
        when(userRepository.findActiveAdministratorsForUpdate()).thenReturn(List.of(lastAdmin));
        assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> authService.deleteUser(7L));
        verify(userRepository, never()).deleteById(any());
    }

    @Test void logoutRevokesAccessTokenVersionAndRefreshSessions() {
        User user = User.builder().id(7L).tokenVersion(4L).build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        authService.logout(7L);
        assertEquals(5L, user.getTokenVersion());
        verify(userRepository).save(user);
        verify(refreshTokenRepository).revokeAllUserTokens(7L);
    }

    @Test void merchantCanBeSuspendedWithoutDependingOnCatalogAvailability() {
        authenticate(UserRole.ADMIN);
        User merchant = User.builder().id(7L).role(UserRole.MERCHANT).assignedCategoryId(1L).assignedCategoryName("Electronics").build();
        when(userRepository.findById(7L)).thenReturn(Optional.of(merchant));
        when(userRepository.save(merchant)).thenReturn(merchant);
        UserDto result = authService.updateUserStatus(7L, AccountStatus.SUSPENDED, false);
        assertFalse(result.getEnabled());
        assertEquals(AccountStatus.SUSPENDED, result.getAccountStatus());
        verifyNoInteractions(productCategoryClient);
    }

    @Test void defaultProductEndpointUsesCurrentDiscoveryRegistration() {
        var discovery = mock(org.springframework.cloud.client.discovery.DiscoveryClient.class);
        var instance = new org.springframework.cloud.client.DefaultServiceInstance("catalog-1", "product-service", "catalog-container", 8082, false);
        when(discovery.getInstances("product-service")).thenReturn(List.of(instance));
        var client = new ProductCategoryClient("http://localhost:8082/", discovery);
        assertEquals("http://catalog-container:8082", client.resolveProductServiceUrl());
    }

    @Test void explicitProductEndpointOverrideBypassesDiscovery() {
        var discovery = mock(org.springframework.cloud.client.discovery.DiscoveryClient.class);
        var client = new ProductCategoryClient("http://configured-catalog:9090/", discovery);
        assertEquals("http://configured-catalog:9090", client.resolveProductServiceUrl());
        verifyNoInteractions(discovery);
    }

    @Test void defaultProductEndpointRemainsLocalBeforeDiscoveryIsReady() {
        var discovery = mock(org.springframework.cloud.client.discovery.DiscoveryClient.class);
        when(discovery.getInstances("product-service")).thenReturn(List.of());
        var client = new ProductCategoryClient("http://localhost:8082", discovery);
        assertEquals("http://localhost:8082", client.resolveProductServiceUrl());
        when(discovery.getInstances("product-service")).thenThrow(new IllegalStateException("Registry reconnecting"));
        assertEquals("http://localhost:8082", client.resolveProductServiceUrl());
    }
}
