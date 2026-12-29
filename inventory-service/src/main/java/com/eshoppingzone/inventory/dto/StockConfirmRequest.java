package com.eshoppingzone.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockConfirmRequest {

    @NotNull(message = "Order ID is required")
    private Long orderId;

    @NotEmpty @Valid
    private List<StockReservationRequest.StockItemRequest> items;
}
