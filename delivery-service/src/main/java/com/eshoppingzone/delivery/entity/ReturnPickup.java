package com.eshoppingzone.delivery.entity;

import com.eshoppingzone.delivery.enums.ReturnPickupStatus;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.Instant;

@Entity
@Table(name = "return_pickups")
@Getter @Setter @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickup {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(name = "order_id", nullable = false, unique = true) private Long orderId;
    @Column(name = "return_request_id", nullable = false, unique = true) private Long returnRequestId;
    @Column(name = "customer_id", nullable = false) private Long customerId;
    @Column(name = "merchant_id", nullable = false) private Long merchantId;
    @Column(name = "delivery_agent_id") private Long deliveryAgentId;
    @Column(name = "delivery_agent_name", length = 100) private String deliveryAgentName;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 30) private ReturnPickupStatus status;
    @Column(nullable = false, length = 1000) private String reason;
    @Column(name = "customer_address", nullable = false, length = 500) private String customerAddress;
    @Column(name = "merchant_address", nullable = false, length = 500) private String merchantAddress;
    @Column(name = "recipient_name", length = 100) private String recipientName;
    @Column(name = "recipient_phone", length = 30) private String recipientPhone;
    @Column(length = 1000) private String remarks;
    @Column(name = "received_by", length = 150) private String receivedBy;
    @Column(name = "assigned_at") private Instant assignedAt;
    @Column(name = "picked_up_at") private Instant pickedUpAt;
    @Column(name = "returned_at") private Instant returnedAt;
    @Version @Column(nullable = false) private Long version;
    @CreationTimestamp @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @UpdateTimestamp @Column(name = "updated_at", nullable = false) private Instant updatedAt;
}
