package com.eshoppingzone.order.dto;

import com.eshoppingzone.order.enums.RefundStatus;
import com.eshoppingzone.order.enums.ReturnStatus;
import lombok.*;
import java.math.BigDecimal;
import java.time.Instant;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderReturnDto {
    private Long id;
    private ReturnStatus status;
    private String reason;
    private String customerRemarks;
    private String remarks;
    private Instant requestedAt;
    private Instant reviewedAt;
    private Instant pickedUpAt;
    private Instant returnedAt;
    private Instant completedAt;
    private Long refundId;
    private BigDecimal refundAmount;
    private RefundStatus refundStatus;
    private Instant restockedAt;
}
