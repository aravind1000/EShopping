package com.eshoppingzone.notification.repository;

import com.eshoppingzone.notification.enums.NotificationStatus;
import com.eshoppingzone.notification.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    Page<Notification> findByRecipientUserId(Long recipientUserId, Pageable pageable);

    Optional<Notification> findByIdAndRecipientUserId(Long id, Long recipientUserId);
    long countByRecipientUserIdAndReadFalse(Long recipientUserId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.read = true WHERE n.recipientUserId = :userId AND n.read = false")
    int markAllRead(@Param("userId") Long userId);

    @Query("SELECT n FROM Notification n WHERE n.recipientUserId = :userId AND (" +
            "(:kind = 'EMAIL' AND n.channel = com.eshoppingzone.notification.enums.NotificationChannel.EMAIL) OR " +
            "(:kind = 'ORDER' AND (n.templateName LIKE '%ORDER%' OR n.templateName LIKE '%DELIVERY%')) OR " +
            "(:kind = 'WALLET' AND (n.templateName LIKE '%WALLET%' OR n.templateName LIKE '%PAYMENT%' OR n.templateName LIKE '%REFUND%'))) ")
    Page<Notification> findFilteredForUser(@Param("userId") Long userId, @Param("kind") String kind, Pageable pageable);

    Page<Notification> findByRecipientEmail(String recipientEmail, Pageable pageable);

    Page<Notification> findByStatus(NotificationStatus status, Pageable pageable);

    List<Notification> findTop50ByStatusOrderByCreatedAtAsc(NotificationStatus status);
}
