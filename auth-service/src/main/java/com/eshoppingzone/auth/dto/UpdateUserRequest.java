package com.eshoppingzone.auth.dto;

import com.eshoppingzone.auth.enums.AccountStatus;
import com.eshoppingzone.auth.enums.UserRole;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateUserRequest {
    @NotNull private UserRole role;
    @NotNull private AccountStatus accountStatus;
    @NotNull private Boolean enabled;
    private Long assignedCategoryId;
    @Size(max = 100) private String assignedCategoryName;
}
