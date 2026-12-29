package com.eshoppingzone.delivery.service;

import com.eshoppingzone.delivery.dto.*;
import com.eshoppingzone.delivery.entity.*;
import com.eshoppingzone.delivery.enums.*;
import com.eshoppingzone.delivery.exception.*;
import com.eshoppingzone.delivery.repository.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReturnPickupServiceTest {
    @Test void aClaimedReturnCanBeReleasedAndReclaimedOnlyBeforeCollection() {
        var pickup = ReturnPickup.builder().id(1L).orderId(10L).returnRequestId(2L)
                .deliveryAgentId(4L).deliveryAgentName("Courier").assignedAt(java.time.Instant.now()).status(ReturnPickupStatus.ASSIGNED).build();
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(pickup));
        var released = update(ReturnPickupStatus.AVAILABLE, null);
        assertNull(released.getDeliveryAgentId());
        assertNull(released.getAssignedAt());
        service.claim(1L, 7L, "Next courier");
        assertEquals(7L, pickup.getDeliveryAgentId());
        service.update(1L, ReturnPickupUpdateRequest.builder().status(ReturnPickupStatus.PICKED_UP).build(), 7L, UserRole.DELIVERY_AGENT);
        assertThrows(BadRequestException.class, () -> service.update(1L, ReturnPickupUpdateRequest.builder()
                .status(ReturnPickupStatus.AVAILABLE).build(), 7L, UserRole.DELIVERY_AGENT));
    }
    @Mock ReturnPickupRepository repository;
    @Mock DeliveryRepository deliveries;
    @Mock DeliveryEventOutbox eventOutbox;
    @InjectMocks ReturnPickupService service;



    @Test void createsOneReversePickupWithoutChangingOriginalShipment() {
        Delivery original = Delivery.builder().orderId(10L).customerId(5L).merchantId(8L)
                .status(DeliveryStatus.DELIVERED).shippingAddressSnapshot("Customer address")
                .pickupAddressSnapshot("Merchant address").build();
        when(deliveries.findByOrderIdForUpdate(10L)).thenReturn(Optional.of(original));
        when(repository.saveAndFlush(any())).thenAnswer(i -> { ReturnPickup p = i.getArgument(0); p.setId(99L); return p; });
        var result = service.create(10L, ReturnPickupCreateRequest.builder().returnRequestId(2L).reason("Damaged").build());
        assertEquals(ReturnPickupStatus.AVAILABLE, result.getStatus());
        assertEquals("Customer address", result.getCustomerAddress());
        assertEquals("Merchant address", result.getMerchantAddress());
        assertEquals(DeliveryStatus.DELIVERED, original.getStatus());
        verify(deliveries, never()).save(any());
    }

    @Test void onlyOneAgentCanClaimAndClaimRetryDoesNotPublishAgain() {
        var pickup = ReturnPickup.builder().id(1L).orderId(10L).returnRequestId(2L).status(ReturnPickupStatus.AVAILABLE).build();
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(pickup));
        assertEquals(4L, service.claim(1L, 4L, "Courier").getDeliveryAgentId());
        service.claim(1L, 4L, "Courier");
        assertThrows(BadRequestException.class, () -> service.claim(1L, 7L, "Other"));
        verify(repository, times(1)).save(any());
        verify(eventOutbox, times(1)).enqueue(eq("return.pickup.status.changed"), any(Object.class));
    }

    @Test void preventsStatusSkippingAndRequiresMerchantReceiver() {
        var pickup = ReturnPickup.builder().id(1L).orderId(10L).returnRequestId(2L)
                .deliveryAgentId(4L).status(ReturnPickupStatus.ASSIGNED).build();
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(pickup));
        assertThrows(BadRequestException.class, () -> update(ReturnPickupStatus.RETURNED_TO_MERCHANT, "Receiver"));
        update(ReturnPickupStatus.PICKED_UP, null);
        update(ReturnPickupStatus.IN_TRANSIT, null);
        assertThrows(BadRequestException.class, () -> update(ReturnPickupStatus.RETURNED_TO_MERCHANT, "  "));
        var handedOver = update(ReturnPickupStatus.RETURNED_TO_MERCHANT, "Merchant representative");
        assertNotNull(handedOver.getReturnedAt());
        assertEquals("Merchant representative", handedOver.getReceivedBy());
    }

    @Test void anotherAgentCannotChangeAssignedPickup() {
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(ReturnPickup.builder()
                .deliveryAgentId(7L).status(ReturnPickupStatus.ASSIGNED).build()));
        assertThrows(ForbiddenException.class, () -> update(ReturnPickupStatus.PICKED_UP, null));
        verify(repository, never()).save(any());
    }

    private ReturnPickupDto update(ReturnPickupStatus status, String receiver) {
        return service.update(1L, ReturnPickupUpdateRequest.builder().status(status).receivedBy(receiver).build(), 4L, UserRole.DELIVERY_AGENT);
    }
}
