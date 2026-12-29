package com.eshoppingzone.product.service;

import com.eshoppingzone.product.dto.ProductCreateRequest;
import com.eshoppingzone.product.dto.ProductUpdateRequest;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ProductInputValidationTest {
    @Test
    void rejectsBlankEditsAndSpecificationNamesThatCannotBePersisted() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var request = ProductUpdateRequest.builder().name("   ").description("\n\t")
                    .specifications(Map.of("x".repeat(101), "value")).build();
            var violations = validator.validate(request);
            assertEquals(3, violations.size());
            assertTrue(validator.validate(ProductUpdateRequest.builder().build()).isEmpty(),
                    "Omitted optional fields must remain valid for partial updates");
        }
    }

    @Test
    void rejectsUnrepresentablePricesInsteadOfSilentlyRoundingOrFailingInDatabase() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertFalse(validator.validate(ProductUpdateRequest.builder().price(new BigDecimal("19.999")).build()).isEmpty());
            assertFalse(validator.validate(ProductUpdateRequest.builder().price(new BigDecimal("100000000000000000.00")).build()).isEmpty());
            assertTrue(validator.validate(ProductUpdateRequest.builder().price(new BigDecimal("19.99")).build()).isEmpty());
            var create = ProductCreateRequest.builder().name("Valid product").description("Details")
                    .price(new BigDecimal("19.999")).categoryId(1L).build();
            assertFalse(validator.validate(create).isEmpty());
        }
    }
}
