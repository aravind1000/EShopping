package com.eshoppingzone.order.dto;

import lombok.*;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupDto {
    private Long id;
    private Long orderId;
    private Long returnRequestId;
    private String status;
    private Instant pickedUpAt;
    private Instant returnedAt;
    private String remarks;
}
