package com.eshoppingzone.delivery.dto;

import com.eshoppingzone.delivery.enums.ReturnPickupStatus;
import jakarta.validation.constraints.*;
import lombok.*;

@Data @Builder @NoArgsConstructor @AllArgsConstructor
public class ReturnPickupUpdateRequest {
    @NotNull private ReturnPickupStatus status;
    @Size(max = 1000) private String remarks;
    @Size(max = 150) private String receivedBy;
}
