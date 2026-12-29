package com.eshoppingzone.order.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderReturnReviewRequest {
    @NotNull private Boolean approved;
    @Size(max = 1000) private String remarks;
}
