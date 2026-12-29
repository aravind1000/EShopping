package com.eshoppingzone.order.event;

import lombok.*;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupStatusChangedEvent {
    private String eventId;
    private Long orderId;
    private Long returnRequestId;
    private String status;
    private Instant timestamp;
    private String remarks;
}
