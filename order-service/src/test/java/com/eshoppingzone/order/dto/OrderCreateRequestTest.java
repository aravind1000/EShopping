package com.eshoppingzone.order.dto;

import com.eshoppingzone.order.enums.PaymentMethod;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderCreateRequestTest {

    @Test
    void rejectsNonPositiveNestedItemQuantities() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            for (int quantity : List.of(0, -1)) {
                var request = OrderCreateRequest.builder().shippingAddressId(1L).paymentMethod(PaymentMethod.WALLET)
                        .items(List.of(OrderCreateRequest.OrderItemRequest.builder().productId(1L).quantity(quantity).build()))
                        .build();

                assertTrue(validator.validate(request).stream()
                        .anyMatch(violation -> violation.getPropertyPath().toString().equals("items[0].quantity")));
            }
        }
    }
}
