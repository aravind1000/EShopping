package com.eshoppingzone.notification.controller;

import com.eshoppingzone.notification.enums.NotificationStatus;
import com.eshoppingzone.notification.security.SecurityUtils;
import com.eshoppingzone.notification.dto.NotificationDto;
import com.eshoppingzone.notification.dto.SendNotificationRequest;
import com.eshoppingzone.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notification Controller", description = "Endpoints for user alerts, event notification tracking, and broadcast logs")
@SecurityRequirement(name = "Bearer Authentication")
public class NotificationController {

    private final NotificationService notificationService;

    @PostMapping("/send")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Trigger a notification to a specific email/user")
    public ResponseEntity<NotificationDto> sendNotification(@Valid @RequestBody SendNotificationRequest request) {
        Long currentUserId = SecurityUtils.getCurrentUserId();
        if (SecurityUtils.getCurrentUserRole() != com.eshoppingzone.notification.enums.UserRole.ADMIN) {
            String email = SecurityUtils.getCurrentUserPrincipal().map(p -> p.getEmail()).orElse("");
            if ((request.getRecipientUserId() != null && !currentUserId.equals(request.getRecipientUserId()))
                    || (request.getRecipientEmail() != null && !request.getRecipientEmail().isBlank() && !email.equalsIgnoreCase(request.getRecipientEmail()))) {
                throw new com.eshoppingzone.notification.exception.ForbiddenException("You can only send notifications to your own account");
            }
            request.setRecipientUserId(currentUserId);
            request.setRecipientEmail(request.getChannel() == null || request.getChannel() == com.eshoppingzone.notification.enums.NotificationChannel.EMAIL ? email : "");
        }
        NotificationDto notification = notificationService.sendNotification(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(notification);
    }

    @GetMapping("/my-notifications")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get notification history for the authenticated user")
    public ResponseEntity<Page<NotificationDto>> getMyNotifications(
            @PageableDefault(size = 10, sort = {"createdAt", "id"}, direction = Sort.Direction.DESC) Pageable pageable,
            @RequestParam(defaultValue = "ALL") String kind) {
        Long userId = SecurityUtils.getCurrentUserId();
        Page<NotificationDto> notifications = notificationService.getMyNotifications(userId, pageable, kind);
        return ResponseEntity.ok(notifications);
    }

    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    public java.util.Map<String, Long> getUnreadCount() {
        return java.util.Map.of("count", notificationService.getUnreadCount(SecurityUtils.getCurrentUserId()));
    }

    @PatchMapping("/{id}/read")
    @PreAuthorize("isAuthenticated()")
    public NotificationDto markAsRead(@PathVariable Long id) {
        return notificationService.markAsRead(SecurityUtils.getCurrentUserId(), id);
    }

    @PatchMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Void> markAllAsRead() {
        notificationService.markAllAsRead(SecurityUtils.getCurrentUserId());
        return ResponseEntity.noContent().build();
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Get all system notification logs with optional status filter (Admin only)")
    public ResponseEntity<Page<NotificationDto>> getAllNotifications(
            @RequestParam(required = false) NotificationStatus status,
            @PageableDefault(size = 10, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        Page<NotificationDto> notifications = notificationService.getAllNotifications(status, pageable);
        return ResponseEntity.ok(notifications);
    }
    
}
