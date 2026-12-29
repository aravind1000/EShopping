package com.eshoppingzone.notification.entity;
import jakarta.persistence.*;
import lombok.*;
@Entity @Table(name="notification_event_receipts") @Getter @NoArgsConstructor
public class NotificationEventReceipt {
 @Id @Column(name="event_id",length=150) private String eventId;
 public NotificationEventReceipt(String eventId){this.eventId=eventId;}
}
