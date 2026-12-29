package com.eshoppingzone.delivery.service;

import com.eshoppingzone.delivery.dto.DeliveryAssignmentRequest;
import com.eshoppingzone.delivery.dto.DeliveryCreateRequest;
import com.eshoppingzone.delivery.dto.DeliveryDto;
import com.eshoppingzone.delivery.dto.DeliveryStatusUpdateRequest;
import com.eshoppingzone.delivery.dto.DeliverySummaryDto;
import com.eshoppingzone.delivery.client.AuthClient;
import com.eshoppingzone.delivery.client.PaymentClient;
import com.eshoppingzone.delivery.event.DeliveryStatusChangedEvent;
import com.eshoppingzone.delivery.enums.PaymentMethod;
import com.eshoppingzone.delivery.enums.DeliveryStatus;
import com.eshoppingzone.delivery.enums.UserRole;
import com.eshoppingzone.delivery.exception.BadRequestException;
import com.eshoppingzone.delivery.exception.ForbiddenException;
import com.eshoppingzone.delivery.entity.Delivery;
import com.eshoppingzone.delivery.repository.DeliveryRepository;
import com.eshoppingzone.delivery.service.impl.DeliveryServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.math.BigDecimal;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    @Test void claimingRetryByTheSameCourierDoesNotPublishDuplicateAssignment() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).deliveryAgentId(4L).status(DeliveryStatus.ASSIGNED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        assertEquals(4L, deliveryService.acceptDelivery(1L, 4L, "Courier").getDeliveryAgentId());
        verify(deliveryRepository, never()).save(any());
        verifyNoInteractions(eventOutbox);
    }

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private DeliveryEventOutbox eventOutbox;

    @Mock private AuthClient authClient;
    @Mock private PaymentClient paymentClient;

    @InjectMocks
    private DeliveryServiceImpl deliveryService;

    @Test
    @DisplayName("Create Delivery - Waits for merchant preparation in CREATED status")
    void testCreateDelivery_Success() {
        DeliveryCreateRequest request = DeliveryCreateRequest.builder()
                .orderId(100L)
                .customerId(50L)
                .merchantId(101L)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .customerNotes("Ring bell")
                .build();

        Delivery saved = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .customerId(50L)
                .merchantId(101L)
                .trackingNumber("TRK-1234567890")
                .status(DeliveryStatus.CREATED)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .customerNotes("Ring bell")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        when(deliveryRepository.findByOrderId(100L)).thenReturn(Optional.empty());
        when(deliveryRepository.save(any(Delivery.class))).thenAnswer(invocation -> {
            Delivery delivery = invocation.getArgument(0);
            assertEquals(DeliveryStatus.CREATED, delivery.getStatus());
            return saved;
        });

        DeliveryDto dto = deliveryService.createDelivery(request);

        assertNotNull(dto);
        assertEquals(DeliveryStatus.CREATED, dto.getStatus());
        assertEquals("TRK-1234567890", dto.getTrackingNumber());
        assertEquals(50L, dto.getCustomerId());
        assertEquals(101L, dto.getMerchantId());
    }

    @Test
    void testMarkReadyForPickup_MakesPreparedDeliveryAvailable() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).merchantId(101L).pickupAddressSnapshot("Merchant store address").status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(delivery);

        DeliveryDto result = deliveryService.markReadyForPickup(1L, 101L, UserRole.MERCHANT, "Packed");

        assertEquals(DeliveryStatus.AVAILABLE, result.getStatus());
        verify(eventOutbox).enqueue(eq("delivery.status.changed"), any(Object.class));
    }

    @Test
    void testMarkReadyForPickup_WrongMerchantCannotDispatchDelivery() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).merchantId(101L).status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));

        assertThrows(ForbiddenException.class, () ->
                deliveryService.markReadyForPickup(1L, 999L, UserRole.MERCHANT, "Packed"));

        assertEquals(DeliveryStatus.CREATED, delivery.getStatus());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testDispatchRequiresRealPickupAddressAndRejectsMissingOwner() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).merchantId(101L).status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        assertThrows(BadRequestException.class, () -> deliveryService.markReadyForPickup(1L, 101L, UserRole.MERCHANT, "Packed"));
        delivery.setMerchantId(null);
        assertThrows(ForbiddenException.class, () -> deliveryService.markReadyForPickup(1L, 101L, UserRole.MERCHANT, "Packed"));
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testRetryCreateUpdatesExistingShipmentPickupAddressWithoutDuplicating() {
        Delivery existing = Delivery.builder().id(1L).orderId(100L).customerId(50L).merchantId(101L).status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByOrderId(100L)).thenReturn(Optional.of(existing));
        when(deliveryRepository.save(existing)).thenReturn(existing);

        DeliveryDto result = deliveryService.createDelivery(DeliveryCreateRequest.builder().orderId(100L)
                .customerId(50L).merchantId(101L).pickupAddressSnapshot("Store 1, City").build());

        assertEquals(1L, result.getId());
        assertEquals("Store 1, City", result.getPickupAddressSnapshot());
        verify(deliveryRepository).save(existing);
    }

    @Test
    @DisplayName("Delivery Agent Self-Accepts Available Delivery - Success")
    void testAcceptDelivery_Success() {
        Delivery existing = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .status(DeliveryStatus.AVAILABLE)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(existing);

        DeliveryDto dto = deliveryService.acceptDelivery(1L, 4L, "delivery_dan");

        assertNotNull(dto);
        assertEquals(DeliveryStatus.ASSIGNED, dto.getStatus());
        assertEquals(4L, dto.getDeliveryAgentId());
        assertEquals("delivery_dan", dto.getDeliveryAgentName());
        verify(eventOutbox, times(1)).enqueue(eq("delivery.status.changed"), any(Object.class));
    }

    @Test
    @DisplayName("Delivery Agent Self-Accept - Already Assigned Throws BadRequestException")
    void testAcceptDelivery_AlreadyAssigned_ThrowsException() {
        Delivery alreadyAssigned = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .deliveryAgentId(9L)
                .status(DeliveryStatus.ASSIGNED)
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(alreadyAssigned));

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                deliveryService.acceptDelivery(1L, 4L, "delivery_dan"));

        assertEquals("Delivery is no longer available for assignment.", ex.getMessage());
    }

    @Test
    @DisplayName("Assign Delivery to Agent by Admin - Success")
    void testAssignDelivery_Success() {
        Delivery existing = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .status(DeliveryStatus.AVAILABLE)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .build();

        DeliveryAssignmentRequest assignReq = DeliveryAssignmentRequest.builder()
                .deliveryAgentId(4L)
                .deliveryAgentName("delivery_dan")
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(existing);

        when(authClient.getDeliveryAgents()).thenReturn(List.of(new AuthClient.AgentAccount(4L, "delivery_dan", "DELIVERY_AGENT", true, "ACTIVE")));

        DeliveryDto dto = deliveryService.assignDelivery(1L, assignReq);

        assertNotNull(dto);
        assertEquals(DeliveryStatus.ASSIGNED, dto.getStatus());
        assertEquals(4L, dto.getDeliveryAgentId());
        verify(eventOutbox, times(1)).enqueue(eq("delivery.status.changed"), any(Object.class));
    }

    @Test
    @DisplayName("Update Delivery Status - Valid Lifecycle Step - Success")
    void testUpdateDeliveryStatus_Success() {
        Delivery existing = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .deliveryAgentId(4L)
                .status(DeliveryStatus.OUT_FOR_DELIVERY)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .build();

        DeliveryStatusUpdateRequest updateReq = DeliveryStatusUpdateRequest.builder()
                .status(DeliveryStatus.DELIVERED)
                .remarks("Delivered to customer")
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(existing);
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(new PaymentClient.PaymentRecord(70L, 100L, "SUCCESS"));

        DeliveryDto dto = deliveryService.updateDeliveryStatus(1L, updateReq, 4L, UserRole.DELIVERY_AGENT);

        assertNotNull(dto);
        assertEquals(DeliveryStatus.DELIVERED, dto.getStatus());
        assertNotNull(dto.getDeliveredAt());
        verify(eventOutbox, times(1)).enqueue(eq("delivery.status.changed"), any(Object.class));
    }

    @Test
    @DisplayName("Update Delivery Status - Invalid Transition - Throws BadRequestException")
    void testUpdateDeliveryStatus_InvalidTransition() {
        Delivery existing = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .deliveryAgentId(4L)
                .status(DeliveryStatus.ASSIGNED)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .build();

        DeliveryStatusUpdateRequest updateReq = DeliveryStatusUpdateRequest.builder()
                .status(DeliveryStatus.DELIVERED) // Jump from ASSIGNED to DELIVERED directly without PICKED_UP
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));

        assertThrows(BadRequestException.class, () ->
                deliveryService.updateDeliveryStatus(1L, updateReq, 4L, UserRole.DELIVERY_AGENT));
    }

    @Test
    @DisplayName("Update Delivery Status - Wrong Agent - Throws ForbiddenException")
    void testUpdateDeliveryStatus_WrongAgent() {
        Delivery existing = Delivery.builder()
                .id(1L)
                .orderId(100L)
                .trackingNumber("TRK-1234567890")
                .deliveryAgentId(4L)
                .status(DeliveryStatus.ASSIGNED)
                .shippingAddressSnapshot("123 Main St, Springfield")
                .build();

        DeliveryStatusUpdateRequest updateReq = DeliveryStatusUpdateRequest.builder()
                .status(DeliveryStatus.PICKED_UP)
                .build();

        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));

        assertThrows(ForbiddenException.class, () ->
                deliveryService.updateDeliveryStatus(1L, updateReq, 999L, UserRole.DELIVERY_AGENT));
        assertEquals(4L, existing.getDeliveryAgentId());
        assertEquals(DeliveryStatus.ASSIGNED, existing.getStatus());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testUpdateDeliveryStatus_UnassignedDeliveryRequiresExplicitAcceptance() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).status(DeliveryStatus.AVAILABLE).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));

        assertThrows(ForbiddenException.class, () -> deliveryService.updateDeliveryStatus(1L,
                DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.ACCEPTED).build(), 4L, UserRole.DELIVERY_AGENT));

        assertNull(delivery.getDeliveryAgentId());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void testOrderCancellationRemovesAvailableDeliveryAndIsIdempotent() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).status(DeliveryStatus.AVAILABLE).build();
        when(deliveryRepository.findByOrderIdForUpdate(100L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any(Delivery.class))).thenReturn(delivery);

        deliveryService.cancelDeliveryForOrder(100L, "Customer cancelled");
        deliveryService.cancelDeliveryForOrder(100L, "Duplicate cancellation");

        assertEquals(DeliveryStatus.CANCELLED, delivery.getStatus());
        verify(deliveryRepository, times(1)).save(delivery);
        verify(eventOutbox, times(1)).enqueue(eq("delivery.status.changed"), any(Object.class));
    }

    @Test
    void testOrderCancellationDoesNotRewindPickedUpDelivery() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).status(DeliveryStatus.PICKED_UP).build();
        when(deliveryRepository.findByOrderIdForUpdate(100L)).thenReturn(Optional.of(delivery));

        deliveryService.cancelDeliveryForOrder(100L, "Late cancellation");

        assertEquals(DeliveryStatus.PICKED_UP, delivery.getStatus());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    @DisplayName("Get Delivery Summary - Returns Counts")
    void testGetDeliverySummary() {
        when(deliveryRepository.count()).thenReturn(10L);
        when(deliveryRepository.countByStatus(DeliveryStatus.AVAILABLE)).thenReturn(3L);
        when(deliveryRepository.countByStatus(DeliveryStatus.ASSIGNED)).thenReturn(2L);
        when(deliveryRepository.countByStatus(DeliveryStatus.ACCEPTED)).thenReturn(0L);
        when(deliveryRepository.countByStatus(DeliveryStatus.PICKED_UP)).thenReturn(2L);
        when(deliveryRepository.countByStatus(DeliveryStatus.OUT_FOR_DELIVERY)).thenReturn(1L);
        when(deliveryRepository.countByStatus(DeliveryStatus.DELIVERED)).thenReturn(2L);
        when(deliveryRepository.countByStatus(DeliveryStatus.FAILED)).thenReturn(0L);
        when(deliveryRepository.countByStatus(DeliveryStatus.CANCELLED)).thenReturn(0L);

        DeliverySummaryDto summary = deliveryService.getDeliverySummary();

        assertNotNull(summary);
        assertEquals(10L, summary.getTotalDeliveries());
        assertEquals(3L, summary.getAvailableDeliveries());
        assertEquals(2L, summary.getAssignedDeliveries());
        assertEquals(2L, summary.getDeliveredDeliveries());
    }

    @Test
    void unpaidDeliveryCannotCompleteOrPublishSuccess() {
        Delivery existing = Delivery.builder().id(1L).orderId(100L).deliveryAgentId(4L).status(DeliveryStatus.OUT_FOR_DELIVERY).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(new PaymentClient.PaymentRecord(70L, 100L, "PENDING"));
        assertThrows(BadRequestException.class, () -> deliveryService.updateDeliveryStatus(1L,
                DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.DELIVERED).build(), 4L, UserRole.DELIVERY_AGENT));
        assertEquals(DeliveryStatus.OUT_FOR_DELIVERY, existing.getStatus());
        verify(deliveryRepository, never()).save(any());
        verifyNoInteractions(eventOutbox);
    }

    @Test
    void deliveredRetryIsIdempotentAndAdminCannotRewindIt() {
        Instant handedOver = Instant.parse("2026-10-15T10:00:00Z");
        Delivery existing = Delivery.builder().id(1L).orderId(100L).deliveryAgentId(4L)
                .status(DeliveryStatus.DELIVERED).actualDeliveryTime(handedOver).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(existing));
        DeliveryDto result = deliveryService.updateDeliveryStatus(1L, DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.DELIVERED).build(), 4L, UserRole.DELIVERY_AGENT);
        assertEquals(handedOver, result.getDeliveredAt());
        assertThrows(BadRequestException.class, () -> deliveryService.updateDeliveryStatus(1L,
                DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.OUT_FOR_DELIVERY).build(), 3L, UserRole.ADMIN));
        verify(deliveryRepository, never()).save(any());
        verifyNoInteractions(eventOutbox, paymentClient);
    }

    @Test
    void cannotAssignUnpreparedShipmentOrAnInactiveCourier() {
        Delivery delivery = Delivery.builder().id(1L).status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        DeliveryAssignmentRequest request = DeliveryAssignmentRequest.builder().deliveryAgentId(4L).build();
        assertThrows(BadRequestException.class, () -> deliveryService.assignDelivery(1L, request));
        verifyNoInteractions(authClient);
        delivery.setStatus(DeliveryStatus.AVAILABLE);
        when(authClient.getDeliveryAgents()).thenReturn(List.of(new AuthClient.AgentAccount(4L,"courier","DELIVERY_AGENT",false,"SUSPENDED")));
        assertThrows(BadRequestException.class, () -> deliveryService.assignDelivery(1L, request));
        assertNull(delivery.getDeliveryAgentId());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void assignmentUsesDirectoryUsernameAndRetryDoesNotPublishTwice() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).customerId(50L).merchantId(101L)
                .customerEmail("actual@example.invalid").recipientName("Actual Recipient").status(DeliveryStatus.AVAILABLE).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any())).thenReturn(delivery);
        when(authClient.getDeliveryAgents()).thenReturn(List.of(new AuthClient.AgentAccount(4L,"real_courier","DELIVERY_AGENT",true,"ACTIVE")));
        DeliveryAssignmentRequest request = DeliveryAssignmentRequest.builder().deliveryAgentId(4L).deliveryAgentName("Fake name").build();
        DeliveryDto first = deliveryService.assignDelivery(1L, request);
        deliveryService.assignDelivery(1L, request);
        assertEquals("real_courier",first.getDeliveryAgentName());
        ArgumentCaptor<DeliveryStatusChangedEvent> event = ArgumentCaptor.forClass(DeliveryStatusChangedEvent.class);
        verify(eventOutbox).enqueue(eq("delivery.status.changed"),event.capture());
        assertEquals(101L,event.getValue().getMerchantId());
        assertEquals(4L,event.getValue().getDeliveryAgentId());
        assertEquals("actual@example.invalid",event.getValue().getCustomerEmail());
        assertEquals("Actual Recipient",event.getValue().getRecipientName());
        verify(deliveryRepository,times(1)).save(any());
    }

    @Test
    void acceptedCourierMayReleaseBeforePickupButCannotCancelOrder() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).deliveryAgentId(4L).status(DeliveryStatus.ACCEPTED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any())).thenReturn(delivery);
        assertThrows(BadRequestException.class, () -> deliveryService.updateDeliveryStatus(1L,
                DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.CANCELLED).build(),4L,UserRole.DELIVERY_AGENT));
        DeliveryDto released=deliveryService.updateDeliveryStatus(1L,DeliveryStatusUpdateRequest.builder().status(DeliveryStatus.AVAILABLE).build(),4L,UserRole.DELIVERY_AGENT);
        assertEquals(DeliveryStatus.AVAILABLE,released.getStatus());
        assertNull(released.getDeliveryAgentId());
    }

    @Test
    void agentSummaryAndFilterAreScopedAndCountBeyondFirstPage() {
        when(deliveryRepository.countByDeliveryAgentIdAndStatus(eq(4L), any(DeliveryStatus.class))).thenReturn(0L);
        when(deliveryRepository.countByDeliveryAgentId(4L)).thenReturn(145L);
        when(deliveryRepository.countByStatus(DeliveryStatus.AVAILABLE)).thenReturn(20L);
        when(deliveryRepository.countByDeliveryAgentIdAndStatus(4L,DeliveryStatus.DELIVERED)).thenReturn(130L);
        when(deliveryRepository.countByDeliveryAgentIdAndStatus(4L,DeliveryStatus.ASSIGNED)).thenReturn(5L);
        when(deliveryRepository.countByDeliveryAgentIdAndStatus(4L,DeliveryStatus.ACCEPTED)).thenReturn(4L);
        DeliverySummaryDto summary=deliveryService.getAgentDeliverySummary(4L);
        assertEquals(145,summary.getTotalDeliveries());
        assertEquals(130,summary.getDeliveredDeliveries());
        assertEquals(9,summary.getAssignedDeliveries());
        assertEquals(20,summary.getAvailableDeliveries());
        PageRequest page=PageRequest.of(2,10);
        Delivery delivery=Delivery.builder().id(1L).deliveryAgentId(4L).status(DeliveryStatus.DELIVERED).build();
        when(deliveryRepository.findByDeliveryAgentIdAndStatus(4L,DeliveryStatus.DELIVERED,page)).thenReturn(new PageImpl<>(List.of(delivery),page,130));
        assertEquals(130,deliveryService.getAgentDeliveries(4L,DeliveryStatus.DELIVERED,page).getTotalElements());
        verify(deliveryRepository,never()).findAll(any(PageRequest.class));
    }

    @Test
    void deliveryCreationPersistsActualPaymentAndContactWithoutInventedValues() {
        when(deliveryRepository.findByOrderId(100L)).thenReturn(Optional.empty());
        when(deliveryRepository.save(any())).thenAnswer(invocation->invocation.getArgument(0));
        DeliveryCreateRequest request=DeliveryCreateRequest.builder().orderId(100L).customerId(50L).merchantId(101L)
                .customerEmail("actual@example.invalid").paymentMethod(PaymentMethod.COD).grossAmount(new BigDecimal("410.00"))
                .shippingAddressSnapshot("Actual address").build();
        DeliveryDto result=deliveryService.createDelivery(request);
        assertEquals(PaymentMethod.COD,result.getPaymentMethod());
        assertEquals(new BigDecimal("410.00"),result.getGrossAmount());
        assertNull(result.getRecipientPhone());
        ArgumentCaptor<Delivery> record=ArgumentCaptor.forClass(Delivery.class);
        verify(deliveryRepository).save(record.capture());
        assertEquals("actual@example.invalid",record.getValue().getCustomerEmail());
    }

    @Test
    void dispatchNotifiesActualActiveCourierIdsOnlyOnce() {
        Delivery delivery = Delivery.builder().id(1L).orderId(100L).customerId(50L).merchantId(101L)
                .pickupAddressSnapshot("Actual merchant store").status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any())).thenReturn(delivery);
        when(authClient.getActiveDeliveryAgentIds()).thenReturn(java.util.Arrays.asList(4L, 8L, 4L, null));
        deliveryService.markReadyForPickup(1L,101L,UserRole.MERCHANT,"Packed");
        deliveryService.markReadyForPickup(1L,101L,UserRole.MERCHANT,"Retry");
        ArgumentCaptor<DeliveryStatusChangedEvent> event = ArgumentCaptor.forClass(DeliveryStatusChangedEvent.class);
        verify(eventOutbox).enqueue(eq("delivery.status.changed"),event.capture());
        assertEquals(List.of(4L,8L),event.getValue().getAvailableAgentIds());
        assertEquals(DeliveryStatus.AVAILABLE,event.getValue().getNewStatus());
        assertEquals(101L,event.getValue().getMerchantId());
        verify(authClient).getActiveDeliveryAgentIds();
    }

    @Test
    void directoryOutageDoesNotDiscardStatusEventOrInventRecipients() {
        Delivery delivery=Delivery.builder().id(1L).orderId(100L).merchantId(101L).customerId(50L)
                .pickupAddressSnapshot("Actual store").status(DeliveryStatus.CREATED).build();
        when(deliveryRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(delivery));
        when(deliveryRepository.save(any())).thenReturn(delivery);
        when(authClient.getActiveDeliveryAgentIds()).thenThrow(new RuntimeException("Directory unavailable"));
        deliveryService.markReadyForPickup(1L,101L,UserRole.MERCHANT,"Packed");
        ArgumentCaptor<DeliveryStatusChangedEvent> event=ArgumentCaptor.forClass(DeliveryStatusChangedEvent.class);
        verify(eventOutbox).enqueue(eq("delivery.status.changed"),event.capture());
        assertTrue(event.getValue().getAvailableAgentIds().isEmpty());
        assertEquals(50L,event.getValue().getCustomerId());
        assertEquals(DeliveryStatus.AVAILABLE,delivery.getStatus());
    }
}

