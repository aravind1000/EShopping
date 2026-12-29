package com.eshoppingzone.delivery.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryAssignmentRequest {

    @NotNull(message = "Delivery Agent User ID is required")
    @Positive
    private Long deliveryAgentId;

    private String deliveryAgentName;
    @Size(max = 500)
    private String notes;
}

