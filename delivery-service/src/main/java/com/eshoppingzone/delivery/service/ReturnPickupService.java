package com.eshoppingzone.delivery.service;

import com.eshoppingzone.delivery.dto.*;
import com.eshoppingzone.delivery.entity.ReturnPickup;
import com.eshoppingzone.delivery.enums.*;
import com.eshoppingzone.delivery.exception.*;
import com.eshoppingzone.delivery.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import java.time.Instant;
import java.util.*;

@Service @RequiredArgsConstructor @Slf4j
public class ReturnPickupService {
    private final ReturnPickupRepository repository;
    private final DeliveryRepository deliveries;
    private final DeliveryEventOutbox eventOutbox;

    @Transactional
    public ReturnPickupDto create(Long orderId, ReturnPickupCreateRequest request) {
        // The original shipment lock also serializes concurrent create/retry requests.
        var delivery = deliveries.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Original delivery not found for this order"));
        var existing = repository.findByOrderId(orderId);
        if (existing.isPresent()) {
            if (!Objects.equals(existing.get().getReturnRequestId(), request.getReturnRequestId())) {
                throw new BadRequestException("This order already has a different return pickup");
            }
            return dto(existing.get());
        }
        if (delivery.getStatus() != DeliveryStatus.DELIVERED) {
            throw new BadRequestException("Only delivered orders can be collected for return");
        }
        if (delivery.getCustomerId() == null || delivery.getMerchantId() == null
                || delivery.getPickupAddressSnapshot() == null || delivery.getPickupAddressSnapshot().isBlank()) {
            throw new BadRequestException("The original shipment is missing the customer or merchant return address");
        }
        var pickup = repository.saveAndFlush(ReturnPickup.builder()
                .orderId(orderId).returnRequestId(request.getReturnRequestId())
                .customerId(delivery.getCustomerId()).merchantId(delivery.getMerchantId())
                .status(ReturnPickupStatus.AVAILABLE).reason(request.getReason().trim())
                .customerAddress(delivery.getShippingAddressSnapshot())
                .merchantAddress(delivery.getPickupAddressSnapshot())
                .recipientName(delivery.getRecipientName()).recipientPhone(delivery.getRecipientPhone()).build());
        publishAfterCommit(pickup);
        return dto(pickup);
    }

    @Transactional(readOnly = true)
    public ReturnPickupDto getByOrder(Long orderId, Long userId, UserRole role) {
        var pickup = repository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Return pickup not found for this order"));
        boolean authorized = role == UserRole.ADMIN
                || (role == UserRole.CUSTOMER && Objects.equals(userId, pickup.getCustomerId()))
                || (role == UserRole.MERCHANT && Objects.equals(userId, pickup.getMerchantId()))
                || (role == UserRole.DELIVERY_AGENT && (Objects.equals(userId, pickup.getDeliveryAgentId())
                    || pickup.getStatus() == ReturnPickupStatus.AVAILABLE));
        if (!authorized) throw new ForbiddenException("You cannot view this return pickup");
        return dto(pickup);
    }

    @Transactional(readOnly = true)
    public Page<ReturnPickupDto> list(String filter, Long userId, UserRole role, Pageable pageable) {
        return switch (filter) {
            case "AVAILABLE" -> repository.findByStatus(ReturnPickupStatus.AVAILABLE, pageable).map(this::dto);
            case "MY_ASSIGNED" -> repository.findByDeliveryAgentId(userId, pageable).map(this::dto);
            case "ALL" -> (role == UserRole.ADMIN ? repository.findAll(pageable)
                    : repository.findVisibleToAgent(userId, pageable)).map(this::dto);
            default -> throw new BadRequestException("Choose ALL, AVAILABLE, or MY_ASSIGNED return pickups");
        };
    }

    @Transactional
    public ReturnPickupDto claim(Long id, Long agentId, String agentName) {
        var pickup = locked(id);
        if (pickup.getStatus() == ReturnPickupStatus.ASSIGNED && Objects.equals(agentId, pickup.getDeliveryAgentId())) {
            return dto(pickup);
        }
        if (pickup.getStatus() != ReturnPickupStatus.AVAILABLE || pickup.getDeliveryAgentId() != null) {
            throw new BadRequestException("This return pickup is no longer available");
        }
        pickup.setDeliveryAgentId(agentId);
        pickup.setDeliveryAgentName(agentName);
        pickup.setAssignedAt(Instant.now());
        pickup.setStatus(ReturnPickupStatus.ASSIGNED);
        repository.save(pickup);
        publishAfterCommit(pickup);
        return dto(pickup);
    }

    @Transactional
    public ReturnPickupDto update(Long id, ReturnPickupUpdateRequest request, Long userId, UserRole role) {
        var pickup = locked(id);
        if (role != UserRole.ADMIN && (role != UserRole.DELIVERY_AGENT
                || !Objects.equals(userId, pickup.getDeliveryAgentId()))) {
            throw new ForbiddenException("You are not assigned to this return pickup");
        }
        var current = pickup.getStatus();
        var target = request.getStatus();
        if (current == target) return dto(pickup);
        boolean valid = switch (current) {
            case ASSIGNED -> target == ReturnPickupStatus.PICKED_UP || target == ReturnPickupStatus.AVAILABLE;
            case PICKED_UP -> target == ReturnPickupStatus.IN_TRANSIT;
            case IN_TRANSIT -> target == ReturnPickupStatus.RETURNED_TO_MERCHANT;
            default -> false;
        };
        if (!valid) throw new BadRequestException("Invalid return pickup transition from " + current + " to " + target);
        if (target == ReturnPickupStatus.RETURNED_TO_MERCHANT
                && (request.getReceivedBy() == null || request.getReceivedBy().isBlank())) {
            throw new BadRequestException("Enter the name of the merchant representative receiving the return");
        }
        pickup.setStatus(target);
        if (target == ReturnPickupStatus.AVAILABLE) {
            pickup.setDeliveryAgentId(null);
            pickup.setDeliveryAgentName(null);
            pickup.setAssignedAt(null);
        }
        if (request.getRemarks() != null) pickup.setRemarks(request.getRemarks().trim());
        if (target == ReturnPickupStatus.PICKED_UP) pickup.setPickedUpAt(Instant.now());
        if (target == ReturnPickupStatus.RETURNED_TO_MERCHANT) {
            pickup.setReturnedAt(Instant.now());
            pickup.setReceivedBy(request.getReceivedBy().trim());
        }
        repository.save(pickup);
        publishAfterCommit(pickup);
        return dto(pickup);
    }

    private ReturnPickup locked(Long id) {
        return repository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Return pickup not found"));
    }

    private void publishAfterCommit(ReturnPickup pickup) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString());
        event.put("orderId", pickup.getOrderId());
        event.put("returnRequestId", pickup.getReturnRequestId());
        event.put("status", pickup.getStatus().name());
        event.put("timestamp", Instant.now());
        event.put("remarks", pickup.getRemarks());
        event.put("customerId", pickup.getCustomerId());
        event.put("merchantId", pickup.getMerchantId());
        event.put("deliveryAgentId", pickup.getDeliveryAgentId());
        eventOutbox.enqueue("return.pickup.status.changed", event);
    }

    private ReturnPickupDto dto(ReturnPickup p) {
        return ReturnPickupDto.builder().id(p.getId()).orderId(p.getOrderId()).returnRequestId(p.getReturnRequestId())
                .customerId(p.getCustomerId()).merchantId(p.getMerchantId()).deliveryAgentId(p.getDeliveryAgentId())
                .deliveryAgentName(p.getDeliveryAgentName()).status(p.getStatus()).reason(p.getReason())
                .customerAddress(p.getCustomerAddress()).merchantAddress(p.getMerchantAddress())
                .recipientName(p.getRecipientName()).recipientPhone(p.getRecipientPhone()).remarks(p.getRemarks())
                .receivedBy(p.getReceivedBy()).requestedAt(p.getCreatedAt()).assignedAt(p.getAssignedAt())
                .pickedUpAt(p.getPickedUpAt()).returnedAt(p.getReturnedAt()).build();
    }
}
