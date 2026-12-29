package com.eshoppingzone.notification.event;

import lombok.*;
import lombok.experimental.SuperBuilder;

@Getter @Setter @SuperBuilder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupStatusChangedEvent extends BaseEvent {
    private Long orderId;
    private Long returnRequestId;
    private Long customerId;
    private Long merchantId;
    private Long deliveryAgentId;
    private String status;
    private String remarks;
}
