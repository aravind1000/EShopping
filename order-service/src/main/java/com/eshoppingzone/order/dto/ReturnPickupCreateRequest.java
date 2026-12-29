package com.eshoppingzone.order.dto;

import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupCreateRequest {
    private Long returnRequestId;
    private String reason;
}
