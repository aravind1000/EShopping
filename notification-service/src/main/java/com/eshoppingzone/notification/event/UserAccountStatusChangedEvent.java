package com.eshoppingzone.notification.event;
import lombok.*;
import lombok.experimental.SuperBuilder;
@Data @SuperBuilder @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode(callSuper=true)
public class UserAccountStatusChangedEvent extends BaseEvent {
 private Long userId; private String username; private String email;
 private String role; private String accountStatus; private boolean enabled;
}
