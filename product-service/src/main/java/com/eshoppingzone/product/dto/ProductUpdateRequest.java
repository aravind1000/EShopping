package com.eshoppingzone.product.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Digits;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductUpdateRequest {

    @Size(min = 2, max = 150, message = "Product name must be between 2 and 150 characters")
    @Pattern(regexp = "(?s).*\\S.*", message = "Product name must not be blank")
    private String name;

    @Size(max = 2000, message = "Description must not exceed 2000 characters")
    @Pattern(regexp = "(?s).*\\S.*", message = "Description must not be blank")
    private String description;

    @DecimalMin(value = "0.01", message = "Price must be greater than 0")
    @Digits(integer = 17, fraction = 2, message = "Price must contain at most 17 whole digits and 2 decimal places")
    private BigDecimal price;

    private Long categoryId;
    private String imageUrl;
    private Boolean active;
    private Map<@NotBlank(message = "Specification name is required")
            @Size(max = 100, message = "Specification names must not exceed 100 characters") String,
            @NotBlank(message = "Specification value is required") String> specifications;
}
