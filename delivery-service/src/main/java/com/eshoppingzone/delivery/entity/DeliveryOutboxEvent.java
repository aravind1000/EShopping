package com.eshoppingzone.delivery.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import java.time.Instant;

@Entity @Table(name = "delivery_outbox_events")
@Getter @Setter @NoArgsConstructor
public class DeliveryOutboxEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "routing_key", nullable = false, length = 100) private String routingKey;
    @Lob @Column(nullable = false, columnDefinition = "LONGTEXT") private String payload;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    public DeliveryOutboxEvent(String routingKey, String payload) { this.routingKey = routingKey; this.payload = payload; }
}
