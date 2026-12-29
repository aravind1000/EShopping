package com.eshoppingzone.delivery.dto;

import jakarta.validation.constraints.*;
import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupCreateRequest {
    @NotNull @Positive private Long returnRequestId;
    @NotBlank @Size(max = 1000) private String reason;
}
