package com.eshoppingzone.delivery.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import java.math.BigDecimal;
import com.eshoppingzone.delivery.enums.PaymentMethod;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryCreateRequest {

    @NotNull(message = "Order ID is required")
    private Long orderId;

    private Long customerId;

    private Long merchantId;

    @Email
    private String customerEmail;

    private PaymentMethod paymentMethod;

    @DecimalMin("0.01")
    private BigDecimal grossAmount;

    @jakarta.validation.constraints.Size(max = 100) private String recipientName;

    @jakarta.validation.constraints.Size(max = 30) private String recipientPhone;

    @NotBlank(message = "Shipping address snapshot is required")
    @jakarta.validation.constraints.Size(max = 500) private String shippingAddressSnapshot;

    @jakarta.validation.constraints.Size(max = 500) private String pickupAddressSnapshot;

    @jakarta.validation.constraints.Size(max = 500) private String customerNotes;
}

