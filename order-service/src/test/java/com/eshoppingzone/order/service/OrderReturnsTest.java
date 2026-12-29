package com.eshoppingzone.order.service;

import com.eshoppingzone.order.client.*;
import com.eshoppingzone.order.dto.*;
import com.eshoppingzone.order.entity.*;
import com.eshoppingzone.order.enums.*;
import com.eshoppingzone.order.event.ReturnPickupStatusChangedEvent;
import com.eshoppingzone.order.exception.*;
import com.eshoppingzone.order.repository.OrderRepository;
import com.eshoppingzone.order.security.ReturnRefundProof;
import com.eshoppingzone.order.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderReturnsTest {
    private static final String SECRET = "test-return-secret-with-at-least-32-characters";
    @Mock OrderRepository orders;
    @Mock ProductClient products;
    @Mock InventoryClient inventory;
    @Mock PaymentClient payments;
    @Mock DeliveryClient delivery;
    @Mock ProfileClient profiles;
    @Mock RabbitTemplate rabbit;
    @InjectMocks OrderServiceImpl service;
    private Order order;

    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "refundSecret", SECRET);
        order = Order.builder().id(10L).customerId(3L).status(OrderStatus.DELIVERED)
                .deliveredAt(Instant.now().minus(2, ChronoUnit.DAYS)).paymentMethod(PaymentMethod.WALLET)
                .totalAmount(new BigDecimal("560.00"))
                .items(List.of(OrderItem.builder().productId(9L).merchantId(2L).quantity(2).build())).build();
    }

    private void locked() { when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order)); }
    private OrderReturnRequest returned(ReturnStatus status) {
        var returned = OrderReturnRequest.builder().id(20L).order(order).status(status)
                .reason("The delivered item is damaged").requestedAt(Instant.now().minus(1, ChronoUnit.DAYS)).build();
        order.setReturnRequest(returned);
        return returned;
    }
    private ReturnPickupDto pickup(String status) {
        return ReturnPickupDto.builder().id(30L).orderId(10L).returnRequestId(20L).status(status)
                .pickedUpAt(Instant.now().minus(2, ChronoUnit.HOURS))
                .returnedAt("RETURNED_TO_MERCHANT".equals(status) ? Instant.now().minus(1, ChronoUnit.HOURS) : null).build();
    }

    @Test void ownerCanRequestReturnWithinWindowAndCustomerDetailsArePreserved() {
        locked();
        doAnswer(invocation -> { order.getReturnRequest().setId(20L); return order; }).when(orders).saveAndFlush(order);
        var result = service.requestReturn(10L, OrderReturnCreateRequest.builder()
                .reason("  The delivered item is damaged  ").remarks("Packaging was torn").build(), 3L);
        assertEquals(ReturnStatus.REQUESTED, result.getReturnRequest().getStatus());
        assertEquals("The delivered item is damaged", result.getReturnRequest().getReason());
        assertEquals("Packaging was torn", result.getReturnRequest().getCustomerRemarks());
        assertFalse(result.isReturnEligible());
        verifyNoInteractions(payments, inventory);
    }

    @Test void otherCustomerCannotCreateReturn() {
        locked();
        assertThrows(ForbiddenException.class, () -> service.requestReturn(10L,
                OrderReturnCreateRequest.builder().reason("The delivered item is damaged").build(), 99L));
        verify(orders, never()).saveAndFlush(any());
        verifyNoInteractions(delivery, payments, inventory);
    }

    @Test void expiredWindowAndUndeliveredOrdersCannotBeReturned() {
        locked();
        order.setDeliveredAt(Instant.now().minus(8, ChronoUnit.DAYS));
        var request = OrderReturnCreateRequest.builder().reason("The delivered item is damaged").build();
        assertThrows(BadRequestException.class, () -> service.requestReturn(10L, request, 3L));
        order.setStatus(OrderStatus.SHIPPED);
        assertThrows(BadRequestException.class, () -> service.requestReturn(10L, request, 3L));
        verifyNoInteractions(payments, inventory);
    }

    @Test void duplicateRequestCannotReplaceRejectedOrPendingHistory() {
        locked();
        returned(ReturnStatus.REJECTED);
        assertThrows(ConflictException.class, () -> service.requestReturn(10L,
                OrderReturnCreateRequest.builder().reason("Another attempt at return").build(), 3L));
        assertEquals(ReturnStatus.REJECTED, order.getReturnRequest().getStatus());
    }

    @Test void legacyDeliveryDateMustComeFromAuthoritativeDelivery() {
        locked();
        order.setDeliveredAt(null);
        when(delivery.getDeliveryByOrderId(10L)).thenReturn(DeliveryDto.builder().orderId(10L)
                .status(DeliveryStatus.DELIVERED).deliveredAt(Instant.now().minus(2, ChronoUnit.DAYS)).build());
        service.requestReturn(10L, OrderReturnCreateRequest.builder().reason("The delivered item is damaged").build(), 3L);
        assertNotNull(order.getDeliveredAt());
        assertEquals(ReturnStatus.REQUESTED, order.getReturnRequest().getStatus());
    }

    @Test void failedPickupCreationLeavesReturnPendingReview() {
        locked();
        returned(ReturnStatus.REQUESTED);
        when(delivery.createReturnPickup(eq(10L), any())).thenThrow(new IllegalStateException("Unavailable"));
        assertThrows(BadRequestException.class, () -> service.reviewReturn(10L,
                OrderReturnReviewRequest.builder().approved(true).build(), 1L));
        assertEquals(ReturnStatus.REQUESTED, order.getReturnRequest().getStatus());
        verify(orders, never()).save(any());
        verifyNoInteractions(payments, inventory);
    }

    @Test void approvalCreatesPickupButDoesNotRefund() {
        locked();
        returned(ReturnStatus.REQUESTED).setCustomerRemarks("Torn packaging");
        when(delivery.createReturnPickup(eq(10L), any())).thenReturn(pickup("AVAILABLE"));
        var result = service.reviewReturn(10L, OrderReturnReviewRequest.builder().approved(true).remarks("Approved").build(), 1L);
        assertEquals(ReturnStatus.APPROVED, result.getReturnRequest().getStatus());
        assertEquals("Torn packaging", result.getReturnRequest().getCustomerRemarks());
        assertEquals("Approved", result.getReturnRequest().getRemarks());
        verifyNoInteractions(payments, inventory);
    }

    @Test void rejectionNeedsReasonAndRetainsCustomerExplanation() {
        locked();
        returned(ReturnStatus.REQUESTED);
        assertThrows(BadRequestException.class, () -> service.reviewReturn(10L,
                OrderReturnReviewRequest.builder().approved(false).build(), 1L));
        var result = service.reviewReturn(10L,
                OrderReturnReviewRequest.builder().approved(false).remarks("Outside the product return policy").build(), 1L);
        assertEquals(ReturnStatus.REJECTED, result.getReturnRequest().getStatus());
        assertEquals("The delivered item is damaged", result.getReturnRequest().getReason());
        verifyNoInteractions(delivery, payments, inventory);
    }

    @Test void completionRequiresCurrentMerchantReceiptBeforeAnyRefund() {
        locked();
        returned(ReturnStatus.RETURNED_TO_MERCHANT);
        when(delivery.getReturnPickup(10L)).thenReturn(pickup("IN_TRANSIT"));
        assertThrows(BadRequestException.class, () -> service.completeReturn(10L, null));
        verifyNoInteractions(payments, inventory);
    }

    @Test void receiptRefundsFullPaymentWithBoundProofAndRestocksOnce() {
        locked();
        returned(ReturnStatus.IN_TRANSIT).setReason("Damaged: " + "x".repeat(991));
        when(delivery.getReturnPickup(10L)).thenReturn(pickup("RETURNED_TO_MERCHANT"));
        when(payments.getPaymentByOrderId(10L)).thenReturn(PaymentDto.builder().id(40L).orderId(10L)
                .customerId(3L).amount(new BigDecimal("560")).status(PaymentStatus.SUCCESS).build());
        when(payments.refundReturnedOrder(eq(40L), any(), anyString())).thenReturn(RefundDto.builder()
                .id(50L).amount(new BigDecimal("560")).status(RefundStatus.SUCCESS).build());
        var result = service.completeReturn(10L, OrderReturnCompleteRequest.builder().remarks("Received and inspected").build());
        assertEquals(OrderStatus.RETURNED, result.getStatus());
        assertEquals(ReturnStatus.COMPLETED, result.getReturnRequest().getStatus());
        assertEquals(50L, result.getReturnRequest().getRefundId());
        assertEquals(1000, result.getReturnRequest().getReason().length());
        assertNotNull(result.getReturnRequest().getRestockedAt());
        verify(payments).refundReturnedOrder(eq(40L), argThat(request -> request.getReturnId().equals(20L)
                        && request.getReason().length() == 500 && request.getReason().startsWith("Order return: Damaged: ")),
                argThat(proof -> ReturnRefundProof.valid(SECRET, proof, 40L, 10L, 3L, 20L, new BigDecimal("560"), Instant.now())));
        service.completeReturn(10L, null);
        verify(payments, times(1)).refundReturnedOrder(anyLong(), any(), anyString());
        verify(inventory, times(1)).releaseStock(argThat(request -> request.getOrderId().equals(10L)
                && request.getItems().get(0).getQuantity() == 2));
    }

    @Test void unconfirmedRefundDoesNotRestockOrCompleteReturn() {
        locked();
        returned(ReturnStatus.RETURNED_TO_MERCHANT);
        when(delivery.getReturnPickup(10L)).thenReturn(pickup("RETURNED_TO_MERCHANT"));
        when(payments.getPaymentByOrderId(10L)).thenReturn(PaymentDto.builder().id(40L).orderId(10L)
                .customerId(3L).amount(new BigDecimal("560")).status(PaymentStatus.SUCCESS).build());
        when(payments.refundReturnedOrder(eq(40L), any(), anyString())).thenReturn(RefundDto.builder().status(RefundStatus.PENDING).build());
        assertThrows(BadRequestException.class, () -> service.completeReturn(10L, null));
        assertEquals(OrderStatus.DELIVERED, order.getStatus());
        assertEquals(ReturnStatus.RETURNED_TO_MERCHANT, order.getReturnRequest().getStatus());
        verifyNoInteractions(inventory);
    }

    @Test void staleOrMismatchedPickupEventsCannotRegressReturn() {
        locked();
        returned(ReturnStatus.RETURNED_TO_MERCHANT);
        service.updateReturnPickup(ReturnPickupStatusChangedEvent.builder().orderId(10L).returnRequestId(20L)
                .status("PICKED_UP").timestamp(Instant.now()).build());
        assertEquals(ReturnStatus.RETURNED_TO_MERCHANT, order.getReturnRequest().getStatus());
        service.updateReturnPickup(ReturnPickupStatusChangedEvent.builder().orderId(10L).returnRequestId(999L)
                .status("RETURNED_TO_MERCHANT").timestamp(Instant.now()).build());
        assertEquals(ReturnStatus.RETURNED_TO_MERCHANT, order.getReturnRequest().getStatus());
    }

    @Test void adminCannotForgeDeliveredOrRefundedThroughMerchantStatusEndpoint() {
        order.setStatus(OrderStatus.CONFIRMED);
        when(orders.findByIdForUpdate(10L)).thenReturn(Optional.of(order));
        assertThrows(BadRequestException.class, () -> service.updateMerchantOrderStatus(10L, OrderStatus.DELIVERED, null, 1L, UserRole.ADMIN));
        assertThrows(BadRequestException.class, () -> service.updateMerchantOrderStatus(10L, OrderStatus.REFUNDED, null, 1L, UserRole.ADMIN));
        verifyNoInteractions(delivery, payments, inventory);
    }

    @Test void courierCanReadOnlyAnOrderAssignedToThem() {
        order.setOrderNumber("ORD-ASSIGNED");
        when(orders.findByIdWithItems(10L)).thenReturn(Optional.of(order));
        when(orders.findByOrderNumber("ORD-ASSIGNED")).thenReturn(Optional.of(order));
        when(delivery.getDeliveryByOrderId(10L)).thenReturn(DeliveryDto.builder().orderId(10L).deliveryAgentId(7L).build());
        assertThrows(ForbiddenException.class, () -> service.getOrderById(10L, 99L, UserRole.DELIVERY_AGENT));
        assertThrows(ForbiddenException.class, () -> service.getOrderByOrderNumber("ORD-ASSIGNED", 99L, UserRole.DELIVERY_AGENT));
        assertEquals(10L, service.getOrderById(10L, 7L, UserRole.DELIVERY_AGENT).getId());
        assertEquals(10L, service.getOrderByOrderNumber("ORD-ASSIGNED", 7L, UserRole.DELIVERY_AGENT).getId());
    }
}
