package com.eshoppingzone.auth.event;

import com.eshoppingzone.auth.enums.UserRole;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class UserRegisteredEvent extends BaseEvent {
    private Long userId;
    private String username;
    private String email;
    private UserRole role;
    private com.eshoppingzone.auth.enums.AccountStatus accountStatus;
    private boolean enabled;
    private java.util.List<Long> adminIds;
}
