package com.eshoppingzone.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class OrderReturnCreateRequest {
    @NotBlank(message = "A return reason is required")
    @Size(min = 10, max = 1000, message = "Return reason must contain 10 to 1000 characters")
    private String reason;
    @Size(max = 1000)
    private String remarks;
}
