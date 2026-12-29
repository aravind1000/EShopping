package com.eshoppingzone.notification.service.impl;

import com.eshoppingzone.notification.enums.NotificationChannel;
import com.eshoppingzone.notification.enums.NotificationStatus;
import com.eshoppingzone.notification.dto.NotificationDto;
import com.eshoppingzone.notification.dto.SendNotificationRequest;
import com.eshoppingzone.notification.entity.Notification;
import com.eshoppingzone.notification.repository.NotificationRepository;
import com.eshoppingzone.notification.service.EmailService;
import com.eshoppingzone.notification.service.NotificationService;
import com.eshoppingzone.notification.exception.ResourceNotFoundException;
import com.eshoppingzone.notification.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final EmailService emailService;

    @Override
    @Transactional
    public NotificationDto sendNotification(SendNotificationRequest request) {
        NotificationChannel channel = request.getChannel() != null ? request.getChannel() : NotificationChannel.EMAIL;

        if (channel != NotificationChannel.EMAIL && channel != NotificationChannel.IN_APP) {
            throw new BadRequestException("This notification channel is not configured. Choose in-app or email.");
        }
        if (channel == NotificationChannel.EMAIL && !org.springframework.util.StringUtils.hasText(request.getRecipientEmail())) {
            throw new BadRequestException("An email recipient is required for email delivery.");
        }
        if (channel == NotificationChannel.IN_APP && request.getRecipientUserId() == null) {
            throw new BadRequestException("Choose a user to receive the in-app notification.");
        }
        Notification notification = Notification.builder()
                .recipientEmail(request.getRecipientEmail() == null ? "" : request.getRecipientEmail())
                .recipientUserId(request.getRecipientUserId())
                .subject(request.getSubject())
                .content(request.getContent())
                .channel(channel)
                .status(NotificationStatus.PENDING)
                .templateName(org.springframework.util.StringUtils.hasText(request.getTemplateName()) ? request.getTemplateName() : "CUSTOM_ADMIN")
                .build();

        Notification saved = notificationRepository.save(notification);

        try {
            if (channel == NotificationChannel.EMAIL) {
                emailService.sendEmail(saved.getRecipientEmail(), saved.getSubject(), saved.getContent());
            }
            saved.setStatus(NotificationStatus.SENT);
            saved.setSentAt(Instant.now());
        } catch (Exception e) {
            log.error("Failed to deliver notification ID {}: {}", saved.getId(), e.getMessage());
            saved.setStatus(NotificationStatus.FAILED);
            saved.setErrorMessage(e.getMessage());
        }

        return mapToDto(notificationRepository.save(saved));
    }

    @Override
    @Transactional
    public void createAndSend(String email, Long userId, String subject, String content, NotificationChannel channel, String templateName) {
        if (channel == null) {
            channel = NotificationChannel.EMAIL;
        }

        Notification notification = Notification.builder()
                .recipientEmail(email)
                .recipientUserId(userId)
                .subject(subject)
                .content(content)
                .channel(channel)
                .status(NotificationStatus.PENDING)
                .templateName(templateName)
                .build();

        Notification saved = notificationRepository.save(notification);

        try {
            if (channel == NotificationChannel.EMAIL) {
                emailService.sendEmail(saved.getRecipientEmail(), saved.getSubject(), saved.getContent());
            }
            saved.setStatus(NotificationStatus.SENT);
            saved.setSentAt(Instant.now());
        } catch (Exception e) {
            log.error("Failed to deliver event notification ID {}: {}", saved.getId(), e.getMessage());
            saved.setStatus(NotificationStatus.FAILED);
            saved.setErrorMessage(e.getMessage());
        }

        notificationRepository.save(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationDto> getMyNotifications(Long userId, Pageable pageable) {
        return notificationRepository.findByRecipientUserId(userId, pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationDto> getMyNotifications(Long userId, Pageable pageable, String kind) {
        String filter = kind == null ? "ALL" : kind.toUpperCase(java.util.Locale.ROOT);
        if ("ALL".equals(filter)) return getMyNotifications(userId, pageable);
        if (!java.util.Set.of("EMAIL", "ORDER", "WALLET").contains(filter)) {
            throw new BadRequestException("Unknown notification filter");
        }
        return notificationRepository.findFilteredForUser(userId, filter, pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public long getUnreadCount(Long userId) {
        return notificationRepository.countByRecipientUserIdAndReadFalse(userId);
    }

    @Override
    @Transactional
    public NotificationDto markAsRead(Long userId, Long notificationId) {
        Notification notification = notificationRepository.findByIdAndRecipientUserId(notificationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Notification not found"));
        notification.setRead(true);
        return mapToDto(notificationRepository.save(notification));
    }

    @Override
    @Transactional
    public void markAllAsRead(Long userId) {
        notificationRepository.markAllRead(userId);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationDto> getAllNotifications(NotificationStatus status, Pageable pageable) {
        if (status != null) {
            return notificationRepository.findByStatus(status, pageable).map(this::mapToDto);
        }
        return notificationRepository.findAll(pageable).map(this::mapToDto);
    }

    private NotificationDto mapToDto(Notification entity) {
        return NotificationDto.builder()
                .id(entity.getId())
                .recipientEmail(entity.getRecipientEmail())
                .recipientUserId(entity.getRecipientUserId())
                .subject(entity.getSubject())
                .content(entity.getContent())
                .channel(entity.getChannel())
                .status(entity.getStatus())
                .read(entity.isRead())
                .templateName(entity.getTemplateName())
                .errorMessage(entity.getErrorMessage())
                .sentAt(entity.getSentAt())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }
}
