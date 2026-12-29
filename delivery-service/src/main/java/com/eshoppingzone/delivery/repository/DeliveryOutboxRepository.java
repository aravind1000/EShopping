package com.eshoppingzone.delivery.repository;

import com.eshoppingzone.delivery.entity.DeliveryOutboxEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import java.util.List;

public interface DeliveryOutboxRepository extends JpaRepository<DeliveryOutboxEvent, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT e FROM DeliveryOutboxEvent e ORDER BY e.id")
    List<DeliveryOutboxEvent> findPendingForUpdate(Pageable pageable);
}
