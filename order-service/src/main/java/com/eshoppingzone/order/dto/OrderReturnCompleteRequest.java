package com.eshoppingzone.order.dto;

import jakarta.validation.constraints.Size;
import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderReturnCompleteRequest {
    @Size(max = 1000) private String remarks;
}
