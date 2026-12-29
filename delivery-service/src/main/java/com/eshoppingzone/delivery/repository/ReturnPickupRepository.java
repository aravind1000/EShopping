package com.eshoppingzone.delivery.repository;

import com.eshoppingzone.delivery.entity.ReturnPickup;
import com.eshoppingzone.delivery.enums.ReturnPickupStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface ReturnPickupRepository extends JpaRepository<ReturnPickup, Long> {
    Optional<ReturnPickup> findByOrderId(Long orderId);
    Page<ReturnPickup> findByStatus(ReturnPickupStatus status, Pageable pageable);
    Page<ReturnPickup> findByDeliveryAgentId(Long agentId, Pageable pageable);
    @Query("SELECT r FROM ReturnPickup r WHERE r.status = 'AVAILABLE' OR r.deliveryAgentId = :agentId")
    Page<ReturnPickup> findVisibleToAgent(@Param("agentId") Long agentId, Pageable pageable);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM ReturnPickup r WHERE r.id = :id")
    Optional<ReturnPickup> findByIdForUpdate(@Param("id") Long id);
}
