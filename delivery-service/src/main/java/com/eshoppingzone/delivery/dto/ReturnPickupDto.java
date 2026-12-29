package com.eshoppingzone.delivery.dto;

import com.eshoppingzone.delivery.enums.ReturnPickupStatus;
import lombok.*;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupDto {
    private Long id;
    private Long orderId;
    private Long returnRequestId;
    private Long customerId;
    private Long merchantId;
    private Long deliveryAgentId;
    private String deliveryAgentName;
    private ReturnPickupStatus status;
    private String reason;
    private String customerAddress;
    private String merchantAddress;
    private String recipientName;
    private String recipientPhone;
    private String remarks;
    private String receivedBy;
    private Instant requestedAt;
    private Instant assignedAt;
    private Instant pickedUpAt;
    private Instant returnedAt;
}
