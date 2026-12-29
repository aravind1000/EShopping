package com.eshoppingzone.notification.event;
import lombok.*; import lombok.experimental.SuperBuilder;
@Data @SuperBuilder @NoArgsConstructor @AllArgsConstructor @EqualsAndHashCode(callSuper=true)
public class WalletTopUpEvent extends BaseEvent {private Long userId; private java.math.BigDecimal amount;}
