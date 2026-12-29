package com.eshoppingzone.delivery.service.impl;

import com.eshoppingzone.delivery.dto.*;
import com.eshoppingzone.delivery.enums.DeliveryStatus;
import com.eshoppingzone.delivery.enums.UserRole;
import com.eshoppingzone.delivery.event.DeliveryStatusChangedEvent;
import com.eshoppingzone.delivery.exception.BadRequestException;
import com.eshoppingzone.delivery.exception.ForbiddenException;
import com.eshoppingzone.delivery.exception.ResourceNotFoundException;
import com.eshoppingzone.delivery.entity.Delivery;
import com.eshoppingzone.delivery.repository.DeliveryRepository;
import com.eshoppingzone.delivery.service.DeliveryService;
import com.eshoppingzone.delivery.client.AuthClient;
import com.eshoppingzone.delivery.client.PaymentClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import com.eshoppingzone.delivery.service.DeliveryEventOutbox;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class DeliveryServiceImpl implements DeliveryService {

    private final DeliveryRepository deliveryRepository;
    private final DeliveryEventOutbox eventOutbox;
    private final AuthClient authClient;
    private final PaymentClient paymentClient;

    @Override
    @Transactional
    public DeliveryDto createDelivery(DeliveryCreateRequest request) {
        log.info("Creating delivery record for order ID: {}", request.getOrderId());

        var existingDelivery = deliveryRepository.findByOrderId(request.getOrderId());
        if (existingDelivery.isPresent()) {
            log.warn("Delivery record already exists for order ID: {}", request.getOrderId());
            Delivery existing = existingDelivery.get();
            if (!java.util.Objects.equals(existing.getMerchantId(), request.getMerchantId())
                    || !java.util.Objects.equals(existing.getCustomerId(), request.getCustomerId())) {
                throw new ForbiddenException("Delivery ownership does not match this order");
            }
            if (request.getPickupAddressSnapshot() != null && !request.getPickupAddressSnapshot().isBlank()
                    && (existing.getStatus() == DeliveryStatus.CREATED || existing.getStatus() == DeliveryStatus.AVAILABLE)) {
                existing.setPickupAddressSnapshot(request.getPickupAddressSnapshot());
                existing = deliveryRepository.save(existing);
            }
            return mapToDto(existing);
        }

        String trackingNumber = "TRK-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();

        Delivery delivery = Delivery.builder()
                .orderId(request.getOrderId())
                .customerId(request.getCustomerId())
                .merchantId(request.getMerchantId())
                .customerEmail(request.getCustomerEmail())
                .paymentMethod(request.getPaymentMethod())
                .grossAmount(request.getGrossAmount())
                .trackingNumber(trackingNumber)
                .status(DeliveryStatus.CREATED)
                .recipientName(request.getRecipientName())
                .recipientPhone(request.getRecipientPhone())
                .shippingAddressSnapshot(request.getShippingAddressSnapshot())
                .pickupAddressSnapshot(request.getPickupAddressSnapshot())
                .customerNotes(request.getCustomerNotes())
                .estimatedDeliveryTime(Instant.now().plus(Duration.ofDays(3)))
                .build();

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery created with ID {} and tracking number {} in CREATED status (Awaiting merchant preparation)", saved.getId(), trackingNumber);
        return mapToDto(saved);
    }

    @Override
    @Transactional
    public DeliveryDto markReadyForPickup(Long deliveryId, Long merchantId, UserRole role, String remarks) {
        validateRemarks(remarks);
        log.info("Merchant/Admin {} attempting to mark delivery ID {} ready for pickup", merchantId, deliveryId);
        Delivery delivery = deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id: " + deliveryId));

        if (role == UserRole.MERCHANT && !merchantId.equals(delivery.getMerchantId())) {
            throw new ForbiddenException("You are not authorized to manage shipments for other merchants");
        }

        if (delivery.getStatus() != DeliveryStatus.CREATED && delivery.getStatus() != DeliveryStatus.AVAILABLE) {
            throw new BadRequestException("Delivery is already in status " + delivery.getStatus() + " and cannot be set to Ready for Pickup");
        }
        if (delivery.getPickupAddressSnapshot() == null || delivery.getPickupAddressSnapshot().isBlank()) {
            throw new BadRequestException("Add a store pickup address in your profile and dispatch this order from the merchant orders page.");
        }

        DeliveryStatus prevStatus = delivery.getStatus();
        if (prevStatus == DeliveryStatus.AVAILABLE) return mapToDto(delivery);
        delivery.setStatus(DeliveryStatus.AVAILABLE);

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery ID {} marked as AVAILABLE (Ready for Pickup) by merchant ID {}", saved.getId(), merchantId);

        String note = remarks != null ? remarks : "Merchant packaged items and marked ready for courier pickup";
        publishStatusEvent(saved, prevStatus, DeliveryStatus.AVAILABLE, note);
        return mapToDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DeliveryDto> getMerchantDeliveries(Long merchantId, UserRole role, Pageable pageable) {
        if (role == UserRole.ADMIN) {
            return deliveryRepository.findAll(pageable).map(this::mapToDto);
        }
        return deliveryRepository.findByMerchantId(merchantId, pageable).map(this::mapToDto);
    }

    @Override
    @Transactional
    public void cancelDeliveryForOrder(Long orderId, String remarks) {
        deliveryRepository.findByOrderIdForUpdate(orderId).ifPresent(delivery -> {
            DeliveryStatus current = delivery.getStatus();
            if (current != DeliveryStatus.CREATED && current != DeliveryStatus.AVAILABLE
                    && current != DeliveryStatus.ASSIGNED && current != DeliveryStatus.ACCEPTED) {
                return;
            }
            delivery.setStatus(DeliveryStatus.CANCELLED);
            Delivery saved = deliveryRepository.save(delivery);
            publishStatusEvent(saved, current, DeliveryStatus.CANCELLED, remarks);
        });
    }

    @Override
    @Transactional
    public DeliveryDto assignDelivery(Long deliveryId, DeliveryAssignmentRequest request) {
        Delivery delivery = deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id: " + deliveryId));

        if (delivery.getStatus() != DeliveryStatus.AVAILABLE &&
            delivery.getStatus() != DeliveryStatus.ASSIGNED) {
            throw new BadRequestException("Cannot assign or re-assign delivery in current status: " + delivery.getStatus());
        }

        AuthClient.AgentAccount agent;
        try {
            agent = authClient.getDeliveryAgents().stream()
                    .filter(account -> request.getDeliveryAgentId().equals(account.id()))
                    .findFirst().orElseThrow(() -> new BadRequestException("Choose an active delivery agent"));
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BadRequestException("Unable to verify the delivery agent. Please retry.");
        }
        if (!"DELIVERY_AGENT".equals(agent.role()) || !Boolean.TRUE.equals(agent.enabled()) || !"ACTIVE".equals(agent.accountStatus())) {
            throw new BadRequestException("Choose an active delivery agent");
        }
        if (delivery.getStatus() == DeliveryStatus.ASSIGNED && agent.id().equals(delivery.getDeliveryAgentId())) {
            return mapToDto(delivery);
        }

        DeliveryStatus prevStatus = delivery.getStatus();
        delivery.setDeliveryAgentId(request.getDeliveryAgentId());
        delivery.setDeliveryAgentName(agent.username());
        delivery.setStatus(DeliveryStatus.ASSIGNED);
        delivery.setAssignedAt(Instant.now());
        if (request.getNotes() != null) delivery.setNotes(request.getNotes().trim());

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery ID {} assigned to delivery agent ID {}", saved.getId(), request.getDeliveryAgentId());

        publishStatusEvent(saved, prevStatus, DeliveryStatus.ASSIGNED, "Assigned to agent by Admin");
        return mapToDto(saved);
    }

    @Override
    @Transactional
    public DeliveryDto acceptDelivery(Long deliveryId, Long agentId, String agentName) {
        log.info("Delivery Agent {} attempting to self-accept delivery ID {}", agentId, deliveryId);

        Delivery delivery = deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id: " + deliveryId));

        if (agentId.equals(delivery.getDeliveryAgentId()) && delivery.getStatus() == DeliveryStatus.ASSIGNED) {
            return mapToDto(delivery);
        }
        if (delivery.getDeliveryAgentId() != null || delivery.getStatus() != DeliveryStatus.AVAILABLE) {
            throw new BadRequestException("Delivery is no longer available for assignment.");
        }

        DeliveryStatus prevStatus = delivery.getStatus();
        delivery.setDeliveryAgentId(agentId);
        delivery.setDeliveryAgentName(agentName != null ? agentName : "Agent #" + agentId);
        delivery.setStatus(DeliveryStatus.ASSIGNED);
        delivery.setAssignedAt(Instant.now());

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery ID {} accepted by agent ID {}", saved.getId(), agentId);

        publishStatusEvent(saved, prevStatus, DeliveryStatus.ASSIGNED, "Accepted by delivery agent: " + delivery.getDeliveryAgentName());
        return mapToDto(saved);
    }

    @Override
    @Transactional
    public DeliveryDto updateDeliveryStatus(Long deliveryId, DeliveryStatusUpdateRequest request, Long agentId, UserRole role) {
        validateRemarks(request.getRemarks());
        Delivery delivery = deliveryRepository.findByIdForUpdate(deliveryId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id: " + deliveryId));

        DeliveryStatus current = delivery.getStatus();
        DeliveryStatus target = request.getStatus();

        if (role == UserRole.DELIVERY_AGENT) {
            if (delivery.getDeliveryAgentId() == null || !delivery.getDeliveryAgentId().equals(agentId)) {
                throw new ForbiddenException("You are not assigned to this delivery task");
            }
        }

        // Every caller follows the same lifecycle; retries never re-publish financial events.
        validateStatusTransition(current, target);
        if (current == target) return mapToDto(delivery);
        if (role == UserRole.DELIVERY_AGENT && target == DeliveryStatus.CANCELLED) {
            throw new BadRequestException("Release the pickup before collection, or contact support to cancel the order.");
        }
        if (target == DeliveryStatus.DELIVERED) {
            PaymentClient.PaymentRecord payment;
            try {
                payment = paymentClient.getPaymentByOrderId(delivery.getOrderId());
            } catch (Exception ex) {
                throw new BadRequestException("Unable to verify payment. Retry before completing this delivery.");
            }
            if (payment == null || !delivery.getOrderId().equals(payment.orderId()) || !"SUCCESS".equals(payment.status())) {
                throw new BadRequestException("Confirm the order payment or COD cash collection before completing this delivery.");
            }
        }

        delivery.setStatus(target);
        if (request.getRemarks() != null) delivery.setNotes(request.getRemarks().trim());
        if (target == DeliveryStatus.PICKED_UP) {
            delivery.setPickedUpAt(Instant.now());
        } else if (target == DeliveryStatus.DELIVERED) {
            delivery.setActualDeliveryTime(Instant.now());
        } else if (target == DeliveryStatus.AVAILABLE) {
            // Reassignment flow / agent cancellation
            delivery.setDeliveryAgentId(null);
            delivery.setDeliveryAgentName(null);
            delivery.setAssignedAt(null);
            delivery.setPickedUpAt(null);
        }

        Delivery saved = deliveryRepository.save(delivery);
        log.info("Delivery ID {} status transitioned from {} to {}", saved.getId(), current, target);

        publishStatusEvent(saved, current, target, request.getRemarks());
        return mapToDto(saved);
    }

    private void validateStatusTransition(DeliveryStatus current, DeliveryStatus target) {
        if (current == target) {
            return;
        }
        boolean valid = switch (current) {
            case CREATED, AVAILABLE -> false;
            case ASSIGNED -> target == DeliveryStatus.ACCEPTED || target == DeliveryStatus.PICKED_UP || target == DeliveryStatus.AVAILABLE;
            case ACCEPTED -> target == DeliveryStatus.PICKED_UP || target == DeliveryStatus.AVAILABLE;
            case PICKED_UP -> target == DeliveryStatus.OUT_FOR_DELIVERY || target == DeliveryStatus.FAILED;
            case OUT_FOR_DELIVERY -> target == DeliveryStatus.DELIVERED || target == DeliveryStatus.FAILED;
            case DELIVERED, CANCELLED, FAILED -> false;
        };

        if (!valid) {
            throw new BadRequestException("Invalid delivery status transition from " + current + " to " + target);
        }
    }

    private void validateRemarks(String remarks) {
        if (remarks != null && remarks.length() > 500) {
            throw new BadRequestException("Delivery notes must not exceed 500 characters");
        }
    }

    private void publishStatusEvent(Delivery delivery, DeliveryStatus prev, DeliveryStatus next, String remarks) {
            List<Long> availableAgentIds = List.of();
            if (next == DeliveryStatus.AVAILABLE) {
                try {
                    // The auth directory returns only enabled, ACTIVE delivery-agent identifiers.
                    availableAgentIds = authClient.getActiveDeliveryAgentIds().stream()
                            .filter(java.util.Objects::nonNull).distinct().toList();
                } catch (Exception ex) {
                    log.warn("Unable to resolve active delivery agents for pickup {}: {}", delivery.getId(), ex.getMessage());
                }
            }
            DeliveryStatusChangedEvent event = DeliveryStatusChangedEvent.builder()
                    .eventId(UUID.randomUUID().toString())
                    .timestamp(Instant.now())
                    .deliveryId(delivery.getId())
                    .orderId(delivery.getOrderId())
                    .customerId(delivery.getCustomerId())
                    .customerEmail(delivery.getCustomerEmail())
                    .merchantId(delivery.getMerchantId())
                    .recipientName(delivery.getRecipientName())
                    .trackingNumber(delivery.getTrackingNumber())
                    .previousStatus(prev)
                    .newStatus(next)
                    .deliveryAgentId(delivery.getDeliveryAgentId())
                    .deliveryAgentName(delivery.getDeliveryAgentName())
                    .availableAgentIds(availableAgentIds)
                    .remarks(remarks)
                    .build();

            eventOutbox.enqueue("delivery.status.changed", event);
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryDto getDeliveryById(Long id) {
        return deliveryRepository.findById(id)
                .map(this::mapToDto)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with id: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryDto getDeliveryByOrderId(Long orderId) {
        return deliveryRepository.findByOrderId(orderId)
                .map(this::mapToDto)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found for order id: " + orderId));
    }

    @Override
    @Transactional(readOnly = true)
    public DeliveryDto getDeliveryByTrackingNumber(String trackingNumber) {
        return deliveryRepository.findByTrackingNumber(trackingNumber)
                .map(this::mapToDto)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found with tracking number: " + trackingNumber));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DeliveryDto> getAvailableDeliveries(Pageable pageable) {
        return deliveryRepository.findAvailableDeliveries(pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DeliveryDto> getAgentDeliveries(Long agentId, Pageable pageable) {
        return getAgentDeliveries(agentId, null, pageable);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DeliveryDto> getAgentDeliveries(Long agentId, DeliveryStatus status, Pageable pageable) {
        return (status == null ? deliveryRepository.findByDeliveryAgentId(agentId, pageable)
                : deliveryRepository.findByDeliveryAgentIdAndStatus(agentId, status, pageable)).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public DeliverySummaryDto getAgentDeliverySummary(Long agentId) {
        return DeliverySummaryDto.builder()
                .totalDeliveries(deliveryRepository.countByDeliveryAgentId(agentId))
                .availableDeliveries(deliveryRepository.countByStatus(DeliveryStatus.AVAILABLE))
                .assignedDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.ASSIGNED)
                        + deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.ACCEPTED))
                .pickedUpDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.PICKED_UP))
                .outForDeliveryDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.OUT_FOR_DELIVERY))
                .deliveredDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.DELIVERED))
                .failedDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.FAILED))
                .cancelledDeliveries(deliveryRepository.countByDeliveryAgentIdAndStatus(agentId, DeliveryStatus.CANCELLED))
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<DeliveryDto> getAllDeliveries(DeliveryStatus status, Pageable pageable) {
        if (status != null) {
            return deliveryRepository.findByStatus(status, pageable).map(this::mapToDto);
        }
        return deliveryRepository.findAll(pageable).map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public DeliverySummaryDto getDeliverySummary() {
        long total = deliveryRepository.count();
        long available = deliveryRepository.countByStatus(DeliveryStatus.AVAILABLE);
        long assigned = deliveryRepository.countByStatus(DeliveryStatus.ASSIGNED) + deliveryRepository.countByStatus(DeliveryStatus.ACCEPTED);
        long pickedUp = deliveryRepository.countByStatus(DeliveryStatus.PICKED_UP);
        long outForDelivery = deliveryRepository.countByStatus(DeliveryStatus.OUT_FOR_DELIVERY);
        long delivered = deliveryRepository.countByStatus(DeliveryStatus.DELIVERED);
        long failed = deliveryRepository.countByStatus(DeliveryStatus.FAILED);
        long cancelled = deliveryRepository.countByStatus(DeliveryStatus.CANCELLED);

        return DeliverySummaryDto.builder()
                .totalDeliveries(total)
                .availableDeliveries(available)
                .assignedDeliveries(assigned)
                .pickedUpDeliveries(pickedUp)
                .outForDeliveryDeliveries(outForDelivery)
                .deliveredDeliveries(delivered)
                .failedDeliveries(failed)
                .cancelledDeliveries(cancelled)
                .build();
    }

    private DeliveryDto mapToDto(Delivery delivery) {
        return DeliveryDto.builder()
                .id(delivery.getId())
                .orderId(delivery.getOrderId())
                .customerId(delivery.getCustomerId())
                .merchantId(delivery.getMerchantId())
                .paymentMethod(delivery.getPaymentMethod())
                .grossAmount(delivery.getGrossAmount())
                .trackingNumber(delivery.getTrackingNumber())
                .deliveryAgentId(delivery.getDeliveryAgentId())
                .deliveryAgentName(delivery.getDeliveryAgentName())
                .deliveryAgentUsername(delivery.getDeliveryAgentName())
                .status(delivery.getStatus())
                .recipientName(delivery.getRecipientName())
                .recipientPhone(delivery.getRecipientPhone())
                .deliveryAddress(delivery.getShippingAddressSnapshot())
                .shippingAddressSnapshot(delivery.getShippingAddressSnapshot())
                .pickupAddressSnapshot(delivery.getPickupAddressSnapshot())
                .customerNotes(delivery.getCustomerNotes())
                .notes(delivery.getNotes())
                .estimatedDeliveryTime(delivery.getEstimatedDeliveryTime())
                .assignedAt(delivery.getAssignedAt())
                .pickedUpAt(delivery.getPickedUpAt())
                .deliveredAt(delivery.getActualDeliveryTime())
                .createdAt(delivery.getCreatedAt())
                .updatedAt(delivery.getUpdatedAt())
                .build();
    }
}

