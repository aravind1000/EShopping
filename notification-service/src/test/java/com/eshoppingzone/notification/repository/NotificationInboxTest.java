package com.eshoppingzone.notification.repository;

import com.eshoppingzone.notification.entity.Notification;
import com.eshoppingzone.notification.enums.NotificationChannel;
import com.eshoppingzone.notification.enums.NotificationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest(properties = {"spring.flyway.enabled=false", "spring.cloud.config.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect"})
@ContextConfiguration(classes = NotificationInboxTest.DatabaseConfig.class)
class NotificationInboxTest {
    @Configuration
    @EntityScan(basePackageClasses = Notification.class)
    @EnableJpaRepositories(basePackageClasses = NotificationRepository.class)
    static class DatabaseConfig { }
    @Autowired private NotificationRepository repository;

    @Test
    void filtersPaginateAllMatchingAlertsAndReadUpdatesNeverAffectAnotherMerchant() {
        for (int i = 0; i < 13; i++) save(7L, "MERCHANT_ORDER_NEW");
        save(7L, "PAYMENT_SUCCESS");
        save(7L, "DELIVERY_AVAILABLE");
        Notification other = save(8L, "MERCHANT_ORDER_NEW");
        var page = repository.findFilteredForUser(7L, "ORDER", PageRequest.of(1, 10));
        assertEquals(14, page.getTotalElements());
        assertEquals(4, page.getContent().size());
        assertEquals(1, repository.findFilteredForUser(7L, "WALLET", PageRequest.of(0, 10)).getTotalElements());
        assertEquals(15, repository.countByRecipientUserIdAndReadFalse(7L));

        assertEquals(15, repository.markAllRead(7L));
        assertEquals(0, repository.countByRecipientUserIdAndReadFalse(7L));
        assertEquals(1, repository.countByRecipientUserIdAndReadFalse(8L));
        assertTrue(repository.findByIdAndRecipientUserId(other.getId(), 7L).isEmpty());
    }

    private Notification save(Long userId, String type) {
        return repository.saveAndFlush(Notification.builder().recipientUserId(userId).recipientEmail("")
                .subject("Merchant alert").content("Saved order details").templateName(type)
                .channel(NotificationChannel.IN_APP).status(NotificationStatus.SENT).build());
    }
}
