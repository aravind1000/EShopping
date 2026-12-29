package com.eshoppingzone.auth.service.impl;

import com.eshoppingzone.auth.entity.PasswordResetToken;
import com.eshoppingzone.auth.entity.RefreshToken;
import com.eshoppingzone.auth.entity.User;
import com.eshoppingzone.auth.event.AuthEventPublisher;
import com.eshoppingzone.auth.repository.PasswordResetTokenRepository;
import com.eshoppingzone.auth.repository.RefreshTokenRepository;
import com.eshoppingzone.auth.repository.UserRepository;
import com.eshoppingzone.auth.service.AuthService;
import com.eshoppingzone.auth.service.ProductCategoryClient;
import com.eshoppingzone.auth.dto.*;
import com.eshoppingzone.auth.enums.AccountStatus;
import com.eshoppingzone.auth.enums.UserRole;
import com.eshoppingzone.auth.event.PasswordResetCompletedEvent;
import com.eshoppingzone.auth.event.PasswordResetRequestedEvent;
import com.eshoppingzone.auth.event.UserRegisteredEvent;
import com.eshoppingzone.auth.event.UserAccountStatusChangedEvent;
import com.eshoppingzone.auth.security.SecurityUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.eshoppingzone.auth.exception.BadRequestException;
import com.eshoppingzone.auth.exception.ConflictException;
import com.eshoppingzone.auth.exception.ResourceNotFoundException;
import com.eshoppingzone.auth.exception.UnauthorizedException;
import com.eshoppingzone.auth.security.JwtUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

@Service
@Transactional
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final AuthEventPublisher eventPublisher;
    private final ProductCategoryClient productCategoryClient;

    @Value("${app.password-reset.expiration-minutes:15}")
    private long resetExpirationMinutes;

    @Value("${app.password-reset.base-url:http://localhost:4200/reset-password}")
    private String resetBaseUrl;

    public AuthServiceImpl(UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordResetTokenRepository passwordResetTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtUtils jwtUtils,
            AuthEventPublisher eventPublisher,
            ProductCategoryClient productCategoryClient) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordResetTokenRepository = passwordResetTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.eventPublisher = eventPublisher;
        this.productCategoryClient = productCategoryClient;
    }

    @Override
    public UserDto register(RegisterRequest request) {
        if (request.getRole() == UserRole.ADMIN) throw new BadRequestException("Administrator accounts must be created by an administrator");
        return createUser(request, false);
    }

    @Override
    public UserDto adminCreateUser(RegisterRequest request) {
        requireAdmin();
        return createUser(request, true);
    }

    private UserDto createUser(RegisterRequest request, boolean adminCreated) {
        request.setUsername(request.getUsername().trim());
        request.setEmail(request.getEmail().trim().toLowerCase(java.util.Locale.ROOT));
        if (request.getUsername().length() < 3) throw new BadRequestException("Username must contain at least 3 characters");
        if (userRepository.existsByUsername(request.getUsername())) {
            throw new ConflictException("Username is already taken");
        }
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new ConflictException("Email is already registered");
        }

        boolean isPartner = request.getRole() == com.eshoppingzone.auth.enums.UserRole.MERCHANT
                || request.getRole() == com.eshoppingzone.auth.enums.UserRole.DELIVERY_AGENT;
        boolean initialEnabled = adminCreated || !isPartner;
        AccountStatus initialStatus = initialEnabled ? AccountStatus.ACTIVE : AccountStatus.PENDING_APPROVAL;
        String categoryName = request.getRole() == UserRole.MERCHANT ? productCategoryClient.getCategoryName(request.getAssignedCategoryId()) : null;

        User user = User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .role(request.getRole())
                .assignedCategoryId(request.getRole() == UserRole.MERCHANT ? request.getAssignedCategoryId() : null)
                .assignedCategoryName(categoryName)
                .enabled(initialEnabled)
                .accountStatus(initialStatus)
                .build();

        User savedUser = userRepository.save(user);
        log.info("Registered user id: {}, username: {}, role: {}, category: {}", savedUser.getId(), savedUser.getUsername(),
                savedUser.getRole(), savedUser.getAssignedCategoryName());

        UserRegisteredEvent registration = UserRegisteredEvent.builder()
                .userId(savedUser.getId())
                .username(savedUser.getUsername())
                .email(savedUser.getEmail())
                .role(savedUser.getRole())
                .accountStatus(savedUser.getAccountStatus()).enabled(savedUser.isEnabled())
                .adminIds(userRepository.findByRoleAndEnabledTrue(UserRole.ADMIN).stream().map(User::getId).toList())
                .build();
        afterCommit(() -> eventPublisher.publishUserRegistered(registration));

        return mapToUserDto(savedUser);
    }

    @Override
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByUsernameOrEmail(request.getUsernameOrEmail().trim())
                .orElseThrow(() -> new UnauthorizedException("Invalid username or password"));

        boolean passwordMatches = passwordEncoder.matches(request.getPassword(), user.getPassword());

        if (!passwordMatches) {
            throw new UnauthorizedException("Invalid username or password");
        }

        if (!user.isEnabled() || user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new UnauthorizedException("Account is deactivated or suspended");
        }

        String accessToken = jwtUtils.generateAccessToken(user.getId(), user.getUsername(), user.getEmail(),
                user.getRole(), user.getTokenVersion());
        String refreshToken = jwtUtils.generateRefreshToken(user.getId(), user.getUsername());

        String refreshHash = hashToken(refreshToken);
        RefreshToken rt = RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(refreshHash)
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .revoked(false)
                .build();
        refreshTokenRepository.save(rt);

        log.info("User {} logged in successfully", user.getUsername());

        return AuthResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .tokenType("Bearer")
                .expiresIn(86400L)
                .userId(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole())
                .assignedCategoryId(user.getAssignedCategoryId())
                .assignedCategoryName(user.getAssignedCategoryName())
                .build();
    }

    @Override
    public AuthResponse socialLogin(SocialLoginRequest request) {
        throw new BadRequestException("Social sign-in is not configured. Use username and password.");
    }

    @Override
    public AuthResponse refreshToken(RefreshTokenRequest request) {
        String token = request.getRefreshToken();
        if (!jwtUtils.validateToken(token)) {
            throw new UnauthorizedException("Invalid or expired refresh token");
        }

        String tokenHash = hashToken(token);
        RefreshToken storedToken = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new UnauthorizedException("Refresh token not recognized or revoked"));

        if (storedToken.isRevoked() || storedToken.getExpiresAt().isBefore(Instant.now())) {
            throw new UnauthorizedException("Refresh token is expired or revoked");
        }

        User user = userRepository.findById(storedToken.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!user.isEnabled() || user.getAccountStatus() != AccountStatus.ACTIVE) {
            throw new UnauthorizedException("Account is deactivated or suspended");
        }

        // Rotate refresh token
        storedToken.setRevoked(true);
        refreshTokenRepository.save(storedToken);

        String newAccessToken = jwtUtils.generateAccessToken(user.getId(), user.getUsername(), user.getEmail(),
                user.getRole(), user.getTokenVersion());
        String newRefreshToken = jwtUtils.generateRefreshToken(user.getId(), user.getUsername());

        RefreshToken newRt = RefreshToken.builder()
                .userId(user.getId())
                .tokenHash(hashToken(newRefreshToken))
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .revoked(false)
                .build();
        refreshTokenRepository.save(newRt);

        return AuthResponse.builder()
                .accessToken(newAccessToken)
                .refreshToken(newRefreshToken)
                .tokenType("Bearer")
                .expiresIn(86400L)
                .userId(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole())
                .assignedCategoryId(user.getAssignedCategoryId())
                .assignedCategoryName(user.getAssignedCategoryName())
                .build();
    }

    @Override
    public void logout(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found"));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);
        refreshTokenRepository.revokeAllUserTokens(userId);
        log.info("Logged out user: {}", userId);
    }

    @Override
    public void forgotPassword(ForgotPasswordRequest request) {
        // Anti-enumeration: Never throw if user doesn't exist
        Optional<User> userOpt = userRepository.findByEmail(request.getEmail());
        if (userOpt.isEmpty()) {
            log.info("Password reset requested for non-existent email: {}", request.getEmail());
            return;
        }

        User user = userOpt.get();
        String rawToken = generateSecureToken();
        String tokenHash = hashToken(rawToken);

        passwordResetTokenRepository.invalidateAllUserTokens(user.getId());

        Instant expiresAt = Instant.now().plus(resetExpirationMinutes, ChronoUnit.MINUTES);
        PasswordResetToken resetToken = PasswordResetToken.builder()
                .userId(user.getId())
                .tokenHash(tokenHash)
                .expiresAt(expiresAt)
                .used(false)
                .build();
        passwordResetTokenRepository.save(resetToken);

        log.info("Created password reset token for userId: {}", user.getId());

        eventPublisher.publishPasswordResetRequested(PasswordResetRequestedEvent.builder()
                .userId(user.getId())
                .email(user.getEmail())
                .username(user.getUsername())
                .resetToken(rawToken)
                .expiresAt(expiresAt)
                .resetUrl(resetBaseUrl + "?token=" + rawToken)
                .build());
    }

    @Override
    public void resetPassword(ResetPasswordRequest request) {
        String tokenHash = hashToken(request.getToken());

        PasswordResetToken resetToken = passwordResetTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BadRequestException("Invalid or expired password reset token"));

        if (resetToken.isUsed() || resetToken.getExpiresAt().isBefore(Instant.now())) {
            throw new BadRequestException("Invalid or expired password reset token");
        }

        User user = userRepository.findById(resetToken.getUserId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);

        resetToken.setUsed(true);
        resetToken.setUsedAt(Instant.now());
        passwordResetTokenRepository.save(resetToken);

        // Revoke all existing sessions/refresh tokens on password reset
        refreshTokenRepository.revokeAllUserTokens(user.getId());

        log.info("Password successfully reset for userId: {}", user.getId());

        eventPublisher.publishPasswordResetCompleted(PasswordResetCompletedEvent.builder()
                .userId(user.getId())
                .email(user.getEmail())
                .username(user.getUsername())
                .build());
    }

    @Override
    public void changePassword(Long userId, ChangePasswordRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!passwordEncoder.matches(request.getCurrentPassword(), user.getPassword())) {
            throw new BadRequestException("Current password does not match");
        }

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);

        refreshTokenRepository.revokeAllUserTokens(user.getId());
        log.info("Password successfully changed for userId: {}", userId);

        eventPublisher.publishPasswordResetCompleted(PasswordResetCompletedEvent.builder()
                .userId(user.getId())
                .email(user.getEmail())
                .username(user.getUsername())
                .build());
    }

    @Override
    @Transactional(readOnly = true)
    public UserDto getCurrentUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        return mapToUserDto(user);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserDto> getUsersByRole(UserRole role) {
        requireAdmin();
        return userRepository.findByRole(role)
                .stream()
                .map(this::mapToUserDto)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> getActiveDeliveryAgentIds() {
        UserRole role = SecurityUtils.getCurrentUserRole();
        if (role != UserRole.MERCHANT && role != UserRole.ADMIN && role != UserRole.DELIVERY_AGENT) {
            throw new org.springframework.security.access.AccessDeniedException("Only delivery participants can query available courier recipients");
        }
        return userRepository.findByRoleAndEnabledTrue(UserRole.DELIVERY_AGENT).stream()
                .filter(user -> user.getAccountStatus() == AccountStatus.ACTIVE)
                .map(User::getId).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserDto> getAllUsers() {
        requireAdmin();
        return userRepository.findAll()
                .stream()
                .map(this::mapToUserDto)
                .toList();
    }

    @Override
    public UserDto updateUserRole(Long userId, UserRole role) {
        requireAdmin();
        if (userId.equals(SecurityUtils.getCurrentUserId()) && role != UserRole.ADMIN) throw new BadRequestException("You cannot remove your own administrator access");
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        User saved = saveAccount(user, role, user.getAssignedCategoryId(), user.getAccountStatus(), user.isEnabled());
        log.info("Updated user {} role to {}", userId, role);
        return mapToUserDto(saved);
    }

    @Override
    public UserDto updateUserStatus(Long userId, AccountStatus status, Boolean enabled) {
        requireAdmin();
        if (userId.equals(SecurityUtils.getCurrentUserId()) && ((status != null && status != AccountStatus.ACTIVE) || Boolean.FALSE.equals(enabled))) throw new BadRequestException("You cannot deactivate your own administrator account");
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        AccountStatus nextStatus = status != null ? status : enabled != null ? (enabled ? AccountStatus.ACTIVE : AccountStatus.DEACTIVATED) : user.getAccountStatus();
        boolean nextEnabled = enabled != null ? enabled : nextStatus == AccountStatus.ACTIVE;
        User saved = saveAccount(user, user.getRole(), user.getAssignedCategoryId(), nextStatus, nextEnabled);
        return mapToUserDto(saved);
    }

    @Override
    public UserDto updateUserAccount(Long userId, UpdateUserRequest request) {
        requireAdmin();
        if (userId.equals(SecurityUtils.getCurrentUserId()) && (request.getRole() != UserRole.ADMIN || request.getAccountStatus() != AccountStatus.ACTIVE || !Boolean.TRUE.equals(request.getEnabled())))
            throw new BadRequestException("You cannot remove your own administrator access");
        User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        return mapToUserDto(saveAccount(user, request.getRole(), request.getAssignedCategoryId(), request.getAccountStatus(), request.getEnabled()));
    }

    private User saveAccount(User user, UserRole role, Long categoryId, AccountStatus status, boolean enabled) {
        if (role == null || status == null) throw new BadRequestException("Role and account status are required");
        if (enabled != (status == AccountStatus.ACTIVE)) throw new BadRequestException("Only active accounts can be enabled; activate the account to enable it");
        protectAdministrator(user, role, status, enabled);
        boolean categoryChanged = user.getRole() != role || !java.util.Objects.equals(user.getAssignedCategoryId(), categoryId);
        boolean categoryNeedsValidation = categoryChanged || (enabled && (user.getAccountStatus() != AccountStatus.ACTIVE || user.getAssignedCategoryName() == null || user.getAssignedCategoryName().isBlank()));
        String categoryName = role == UserRole.MERCHANT ? (categoryNeedsValidation ? productCategoryClient.getCategoryName(categoryId) : user.getAssignedCategoryName()) : null;
        AccountStatus previousStatus = user.getAccountStatus();
        boolean previousEnabled = user.isEnabled();
        boolean changed = user.getRole() != role || previousStatus != status || previousEnabled != enabled || !java.util.Objects.equals(user.getAssignedCategoryId(), role == UserRole.MERCHANT ? categoryId : null);
        user.setRole(role);
        user.setAssignedCategoryId(role == UserRole.MERCHANT ? categoryId : null);
        user.setAssignedCategoryName(categoryName);
        user.setAccountStatus(status);
        user.setEnabled(enabled);
        if (changed) user.setTokenVersion(user.getTokenVersion() + 1);
        User saved = userRepository.save(user);
        if (changed) refreshTokenRepository.revokeAllUserTokens(user.getId());
        if (previousStatus != status || previousEnabled != enabled) {
            UserAccountStatusChangedEvent event = UserAccountStatusChangedEvent.builder().userId(saved.getId()).username(saved.getUsername())
                    .email(saved.getEmail()).role(saved.getRole()).accountStatus(status).enabled(enabled).build();
            afterCommit(() -> eventPublisher.publishUserAccountStatusChanged(event));
        }
        return saved;
    }

    private void protectAdministrator(User user, UserRole role, AccountStatus status, boolean enabled) {
        if (user.getRole() != UserRole.ADMIN || !user.isEnabled() || user.getAccountStatus() != AccountStatus.ACTIVE || (role == UserRole.ADMIN && enabled && status == AccountStatus.ACTIVE)) return;
        List<User> administrators = userRepository.findActiveAdministratorsForUpdate();
        Long actorId = SecurityUtils.getCurrentUserId();
        if (administrators.stream().noneMatch(admin -> actorId.equals(admin.getId()))) throw new org.springframework.security.access.AccessDeniedException("The current administrator account is no longer active");
        if (administrators.stream().noneMatch(admin -> !user.getId().equals(admin.getId()))) throw new BadRequestException("The last active administrator cannot be removed");
    }

    @Override
    public UserDto updateUserCategory(Long userId, Long categoryId, String categoryName) {
        requireAdmin();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        if (user.getRole() != UserRole.MERCHANT) throw new BadRequestException("Only merchants can have an assigned category");
        User saved = saveAccount(user, user.getRole(), categoryId, user.getAccountStatus(), user.isEnabled());
        log.info("Updated merchant user {} assigned category to {} ({})", userId, saved.getAssignedCategoryName(), saved.getAssignedCategoryId());
        return mapToUserDto(saved);
    }

    @Override
    public void deleteUser(Long userId) {
        requireAdmin();
        if (userId.equals(SecurityUtils.getCurrentUserId())) throw new BadRequestException("You cannot delete your own administrator account");
        User user = userRepository.findById(userId).orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        protectAdministrator(user, null, AccountStatus.DEACTIVATED, false);
        refreshTokenRepository.revokeAllUserTokens(userId);
        userRepository.deleteById(userId);
        log.info("Deleted user with id: {}", userId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UserDto> getDeliveryAgents() {
        requireAdmin();
        return userRepository.findByRoleAndEnabledTrue(UserRole.DELIVERY_AGENT).stream()
                .filter(user -> user.getAccountStatus() == AccountStatus.ACTIVE).map(this::mapToUserDto).toList();
    }

    private void requireAdmin() {
        if (SecurityUtils.getCurrentUserRole() != UserRole.ADMIN) throw new org.springframework.security.access.AccessDeniedException("Administrator access required");
    }
    private void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() { @Override public void afterCommit() { action.run(); } });
        } else action.run();
    }

    private UserDto mapToUserDto(User user) {
        return UserDto.builder()
                .id(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole())
                .enabled(user.isEnabled())
                .accountStatus(user.getAccountStatus())
                .assignedCategoryId(user.getAssignedCategoryId())
                .assignedCategoryName(user.getAssignedCategoryName())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .build();
    }

    private String generateSecureToken() {
        SecureRandom random = new SecureRandom();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 algorithm not found", e);
        }
    }
}
