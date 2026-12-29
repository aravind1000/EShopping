package com.eshoppingzone.order.service;

import com.eshoppingzone.order.dto.DeliveryDto;
import com.eshoppingzone.order.dto.StockReservationResponse;
import com.eshoppingzone.order.dto.OrderCancelRequest;
import com.eshoppingzone.order.dto.OrderCreateRequest;
import com.eshoppingzone.order.dto.OrderDto;
import com.eshoppingzone.order.dto.PaymentDto;
import com.eshoppingzone.order.dto.RefundDto;
import com.eshoppingzone.order.dto.ProductDto;
import com.eshoppingzone.order.dto.AddressDto;
import com.eshoppingzone.order.enums.*;
import com.eshoppingzone.order.exception.BadRequestException;
import com.eshoppingzone.order.exception.ForbiddenException;
import com.eshoppingzone.order.client.*;
import com.eshoppingzone.order.entity.Order;
import com.eshoppingzone.order.repository.OrderRepository;
import com.eshoppingzone.order.service.impl.OrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Test void lateAndDuplicateDeliveryEventsNeverMoveProgressBackwards() {
        Order order = Order.builder().id(100L).status(OrderStatus.OUT_FOR_DELIVERY).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        orderService.updateOrderStatusFromDelivery(100L, OrderStatus.SHIPPED);
        orderService.updateOrderStatusFromDelivery(100L, OrderStatus.OUT_FOR_DELIVERY);
        assertEquals(OrderStatus.OUT_FOR_DELIVERY, order.getStatus());
        verify(orderRepository, never()).save(any());
        java.time.Instant deliveredAt = java.time.Instant.now().minusSeconds(30);
        orderService.updateOrderStatusFromDelivery(100L, OrderStatus.DELIVERED, deliveredAt);
        assertEquals(OrderStatus.DELIVERED, order.getStatus());
        assertEquals(deliveredAt, order.getDeliveredAt());
    }

    @Test void readingAnOrderReconcilesProgressWhenItsDeliveryEventWasDelayed() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.READY_FOR_PICKUP).build();
        when(orderRepository.findByIdWithItems(100L)).thenReturn(Optional.of(order));
        java.time.Instant deliveredAt = java.time.Instant.now().minusSeconds(30);
        when(deliveryClient.getDeliveryByOrderId(100L)).thenReturn(DeliveryDto.builder().orderId(100L)
                .status(DeliveryStatus.DELIVERED).deliveredAt(deliveredAt).build());
        OrderDto result = orderService.getOrderById(100L, 3L, UserRole.CUSTOMER);
        assertEquals(OrderStatus.DELIVERED, result.getStatus());
        assertEquals(deliveredAt, result.getDeliveredAt());
        verify(orderRepository, never()).save(any());
    }

    @Test void administratorDispatchUsesTheMerchantsPickupAddress() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .items(List.of(com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).build())).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any())).thenReturn(order);
        when(profileClient.getAdminUserAddresses(2L)).thenReturn(List.of(AddressDto.builder().streetAddress("Merchant store")
                .city("City").state("State").country("India").postalCode("600001").build()));
        when(deliveryClient.createDelivery(any())).thenReturn(DeliveryDto.builder().id(10L).build());
        when(deliveryClient.markReadyForPickup(eq(10L), any())).thenReturn(DeliveryDto.builder().status(DeliveryStatus.AVAILABLE).build());
        assertEquals(OrderStatus.READY_FOR_PICKUP, orderService.updateMerchantOrderStatus(100L, OrderStatus.READY_FOR_PICKUP, "Packed", 1L, UserRole.ADMIN).getStatus());
        verify(profileClient, never()).getAddresses();
        verify(deliveryClient).createDelivery(argThat(request -> request.getMerchantId().equals(2L)
                && request.getPickupAddressSnapshot().startsWith("Merchant store")));
    }

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProductClient productClient;

    @Mock
    private InventoryClient inventoryClient;

    @Mock
    private PaymentClient paymentClient;

    @Mock
    private DeliveryClient deliveryClient;

    @Mock
    private ProfileClient profileClient;

    @Mock
    private RabbitTemplate rabbitTemplate;

    @InjectMocks
    private OrderServiceImpl orderService;

    private ProductDto sampleProduct;
    private AddressDto sampleAddress;

    @BeforeEach
    void setUp() {
        org.springframework.test.util.ReflectionTestUtils.setField(orderService, "refundSecret", "test-refund-signing-secret-at-least-32-characters");
        sampleProduct = ProductDto.builder()
                .id(1L)
                .name("Laptop")
                .price(new BigDecimal("1000.00"))
                .merchantId(2L)
                .active(true)
                .build();

        sampleAddress = AddressDto.builder()
                .id(1L)
                .streetAddress("123 Street")
                .city("Tech City")
                .state("State")
                .country("Country")
                .postalCode("12345")
                .build();
    }

    @Test
    @DisplayName("Create Order Saga - Success with Wallet Payment")
    void testCreateOrder_Success() {
        OrderCreateRequest request = OrderCreateRequest.builder()
                .shippingAddressId(1L)
                .paymentMethod(PaymentMethod.WALLET)
                .items(List.of(OrderCreateRequest.OrderItemRequest.builder().productId(1L).quantity(2).build()))
                .build();

        when(profileClient.getAddressById(1L)).thenReturn(sampleAddress);
        when(productClient.getProductById(1L)).thenReturn(sampleProduct);

        Order savedOrder = Order.builder()
                .id(100L)
                .orderNumber("ORD-12345678")
                .customerId(3L)
                .customerUsername("customer1")
                .customerEmail("customer1@test.com")
                .status(OrderStatus.CREATED)
                .paymentMethod(PaymentMethod.WALLET)
                .totalAmount(new BigDecimal("2000.00"))
                .items(new ArrayList<>())
                .build();

        when(orderRepository.save(any(Order.class))).thenReturn(savedOrder);
        when(inventoryClient.reserveStock(any())).thenReturn(StockReservationResponse.builder().orderId(100L).successful(true).build());
        when(paymentClient.initiatePayment(any())).thenReturn(PaymentDto.builder().id(50L).status(PaymentStatus.SUCCESS).build());

        OrderDto result = orderService.createOrder(request, 3L, "customer1", "customer1@test.com");

        assertNotNull(result);
        assertEquals(OrderStatus.CONFIRMED, result.getStatus());
        verify(inventoryClient, times(1)).confirmStock(any());
        verify(rabbitTemplate, times(1)).convertAndSend(any(), eq("order.confirmed"), any(Object.class));
    }

    @Test
    @DisplayName("Merchant marks order PROCESSING then READY_FOR_PICKUP - Creates Delivery Job")
    void testMerchantUpdateOrderStatus_ReadyForPickup_CreatesDelivery() {
        com.eshoppingzone.order.entity.OrderItem item = com.eshoppingzone.order.entity.OrderItem.builder()
                .id(1L)
                .productId(1L)
                .productName("Laptop")
                .merchantId(2L)
                .unitPrice(new BigDecimal("1000.00"))
                .quantity(1)
                .totalPrice(new BigDecimal("1000.00"))
                .build();

        Order order = Order.builder()
                .id(100L)
                .orderNumber("ORD-12345678")
                .customerId(3L)
                .status(OrderStatus.CONFIRMED)
                .shippingAddressSnapshot("123 Street, Tech City")
                .items(List.of(item))
                .build();

        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenReturn(order);
        when(deliveryClient.createDelivery(any())).thenReturn(DeliveryDto.builder().id(10L).trackingNumber("TRK-123456").status(DeliveryStatus.CREATED).build());
        when(deliveryClient.markReadyForPickup(eq(10L), any())).thenReturn(DeliveryDto.builder().id(10L).status(DeliveryStatus.AVAILABLE).build());
        when(profileClient.getAddresses()).thenReturn(List.of(AddressDto.builder()
                .streetAddress("Store 1").city("Chennai").state("Tamil Nadu").country("India").postalCode("600001").isDefault(true).build()));

        // Step 1: CONFIRMED -> PROCESSING
        OrderDto processingOrder = orderService.updateMerchantOrderStatus(100L, OrderStatus.PROCESSING, "Packing item", 2L, UserRole.MERCHANT);
        assertEquals(OrderStatus.PROCESSING, processingOrder.getStatus());
        verify(deliveryClient, never()).createDelivery(any());

        // Step 2: PROCESSING -> READY_FOR_PICKUP
        OrderDto readyOrder = orderService.updateMerchantOrderStatus(100L, OrderStatus.READY_FOR_PICKUP, "Packed and ready", 2L, UserRole.MERCHANT);
        assertEquals(OrderStatus.READY_FOR_PICKUP, readyOrder.getStatus());
        verify(deliveryClient, times(1)).createDelivery(any());
        verify(deliveryClient).createDelivery(argThat(request -> "Store 1, Chennai, Tamil Nadu, India, 600001".equals(request.getPickupAddressSnapshot())));
        verify(deliveryClient).markReadyForPickup(eq(10L), argThat(request ->
                request.getStatus() == DeliveryStatus.AVAILABLE && "Packed and ready".equals(request.getRemarks())));
    }

    @Test
    void testMerchantUpdateOrderStatus_DispatchFailureLeavesOrderRetryable() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .items(List.of(com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).build()))
                .build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(deliveryClient.createDelivery(any())).thenReturn(DeliveryDto.builder().id(10L).status(DeliveryStatus.CREATED).build());
        when(deliveryClient.markReadyForPickup(eq(10L), any())).thenThrow(new IllegalStateException("Unavailable"));
        when(profileClient.getAddresses()).thenReturn(List.of(AddressDto.builder().streetAddress("Store").city("City").state("State").country("India").postalCode("600001").build()));

        assertThrows(BadRequestException.class, () -> orderService.updateMerchantOrderStatus(
                100L, OrderStatus.READY_FOR_PICKUP, "Packed", 2L, UserRole.MERCHANT));

        assertEquals(OrderStatus.PROCESSING, order.getStatus());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void testMerchantUpdateOrderStatus_MissingDeliveryLeavesOrderRetryable() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .items(List.of(com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).build()))
                .build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(profileClient.getAddresses()).thenReturn(List.of(AddressDto.builder().streetAddress("Store").city("City").state("State").country("India").postalCode("600001").build()));

        assertThrows(BadRequestException.class, () -> orderService.updateMerchantOrderStatus(
                100L, OrderStatus.READY_FOR_PICKUP, "Packed", 2L, UserRole.MERCHANT));

        assertEquals(OrderStatus.PROCESSING, order.getStatus());
        verify(deliveryClient, never()).markReadyForPickup(any(), any());
        verify(orderRepository, never()).save(any());
    }

    @Test
    void testMerchantDispatchWithoutStoreAddressExplainsRequiredAction() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .items(List.of(com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).build())).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(profileClient.getAddresses()).thenReturn(List.of());

        var exception = assertThrows(BadRequestException.class, () -> orderService.updateMerchantOrderStatus(
                100L, OrderStatus.READY_FOR_PICKUP, "Packed", 2L, UserRole.MERCHANT));

        assertTrue(exception.getMessage().contains("store pickup address"));
        assertEquals(OrderStatus.PROCESSING, order.getStatus());
        verifyNoInteractions(deliveryClient);
    }

    @Test
    void testMerchantCannotReadOtherMerchantsOrderByIdOrNumber() {
        Order order = Order.builder().id(100L).orderNumber("OTHER").customerId(3L)
                .items(List.of(com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).build())).build();
        when(orderRepository.findByIdWithItems(100L)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrderNumber("OTHER")).thenReturn(Optional.of(order));

        assertThrows(ForbiddenException.class, () -> orderService.getOrderById(100L, 99L, UserRole.MERCHANT));
        assertThrows(ForbiddenException.class, () -> orderService.getOrderByOrderNumber("OTHER", 99L, UserRole.MERCHANT));
        assertEquals(100L, orderService.getOrderById(100L, 2L, UserRole.MERCHANT).getId());
    }

    @Test
    void merchantHistoricalMixedOrderShowsOnlyOwnedItemsAndCannotAdvanceWholeOrder() {
        var ownItem = com.eshoppingzone.order.entity.OrderItem.builder().merchantId(2L).productName("Own").totalPrice(new BigDecimal("100.00")).build();
        var otherItem = com.eshoppingzone.order.entity.OrderItem.builder().merchantId(99L).productName("Other merchant").totalPrice(new BigDecimal("150.00")).build();
        Order order = Order.builder().id(100L).orderNumber("MIXED").customerId(3L).status(OrderStatus.CONFIRMED)
                .totalAmount(new BigDecimal("250.00")).items(List.of(ownItem, otherItem)).build();
        when(orderRepository.findByIdWithItems(100L)).thenReturn(Optional.of(order));
        when(orderRepository.findByOrderNumber("MIXED")).thenReturn(Optional.of(order));
        PageRequest pageable = PageRequest.of(0, 10);
        when(orderRepository.findByMerchantId(2L, pageable)).thenReturn(new org.springframework.data.domain.PageImpl<>(List.of(order)));

        assertEquals(List.of("Own"), orderService.getOrderById(100L, 2L, UserRole.MERCHANT).getItems().stream().map(item -> item.getProductName()).toList());
        assertEquals(1, orderService.getOrderByOrderNumber("MIXED", 2L, UserRole.MERCHANT).getItems().size());
        assertEquals(1, orderService.getMerchantOrders(2L, pageable).getContent().get(0).getItems().size());
        assertEquals(new BigDecimal("100.00"), orderService.getOrderById(100L, 2L, UserRole.MERCHANT).getTotalAmount());
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        assertThrows(BadRequestException.class, () -> orderService.updateMerchantOrderStatus(100L, OrderStatus.PROCESSING, "Packing", 2L, UserRole.MERCHANT));
        assertEquals(2, order.getItems().size());
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(deliveryClient);
    }

    @Test
    void testGetMerchantOrders_NoMatchesDoesNotExposeOtherOrders() {
        PageRequest pageable = PageRequest.of(0, 20);
        when(orderRepository.findByMerchantId(999L, pageable)).thenReturn(Page.empty(pageable));

        assertTrue(orderService.getMerchantOrders(999L, pageable).isEmpty());

        verify(orderRepository, never()).findAll(any(org.springframework.data.domain.Pageable.class));
    }

    @Test
    void testCreateOrder_MixedMerchantsRejectedBeforePaymentOrStockReservation() {
        when(profileClient.getAddressById(1L)).thenReturn(sampleAddress);
        OrderCreateRequest request = OrderCreateRequest.builder()
                .shippingAddressId(1L).shippingAddressSnapshot("123 Street")
                .paymentMethod(PaymentMethod.WALLET)
                .items(List.of(OrderCreateRequest.OrderItemRequest.builder().productId(1L).quantity(1).build(),
                        OrderCreateRequest.OrderItemRequest.builder().productId(2L).quantity(1).build()))
                .build();
        when(productClient.getProductById(1L)).thenReturn(sampleProduct);
        when(productClient.getProductById(2L)).thenReturn(ProductDto.builder().id(2L).name("Phone")
                .price(BigDecimal.TEN).merchantId(999L).active(true).build());

        assertThrows(BadRequestException.class, () -> orderService.createOrder(request, 3L, "customer", "customer@test.com"));

        verifyNoInteractions(orderRepository, inventoryClient, paymentClient, deliveryClient);
    }

    @Test
    @DisplayName("Merchant update order status - Unauthorized merchant throws ForbiddenException")
    void testMerchantUpdateOrderStatus_UnauthorizedMerchant() {
        com.eshoppingzone.order.entity.OrderItem item = com.eshoppingzone.order.entity.OrderItem.builder()
                .id(1L)
                .productId(1L)
                .merchantId(2L)
                .unitPrice(new BigDecimal("1000.00"))
                .quantity(1)
                .totalPrice(new BigDecimal("1000.00"))
                .build();

        Order order = Order.builder()
                .id(100L)
                .customerId(3L)
                .status(OrderStatus.CONFIRMED)
                .items(List.of(item))
                .build();

        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));

        assertThrows(ForbiddenException.class, () ->
                orderService.updateMerchantOrderStatus(100L, OrderStatus.PROCESSING, "Packing item", 999L, UserRole.MERCHANT));
    }

    @Test
    @DisplayName("Get Order Delivery - Customer views their own order delivery")
    void testGetOrderDelivery_Customer_Success() {
        Order order = Order.builder()
                .id(100L)
                .customerId(3L)
                .items(List.of())
                .build();

        when(orderRepository.findByIdWithItems(100L)).thenReturn(Optional.of(order));
        when(deliveryClient.getDeliveryByOrderId(100L)).thenReturn(DeliveryDto.builder().id(10L).trackingNumber("TRK-123").status(DeliveryStatus.AVAILABLE).build());

        DeliveryDto result = orderService.getOrderDelivery(100L, 3L, UserRole.CUSTOMER);
        assertNotNull(result);
        assertEquals("TRK-123", result.getTrackingNumber());
    }

    @Test
    @DisplayName("Get Order Delivery - Customer accessing other customer's order delivery throws Forbidden")
    void testGetOrderDelivery_Forbidden() {
        Order order = Order.builder()
                .id(100L)
                .customerId(3L)
                .items(List.of())
                .build();

        when(orderRepository.findByIdWithItems(100L)).thenReturn(Optional.of(order));

        assertThrows(ForbiddenException.class, () ->
                orderService.getOrderDelivery(100L, 999L, UserRole.CUSTOMER));
    }

    @Test
    @DisplayName("Create Order Saga - Stock Reservation Fails - Order Cancelled")
    void testCreateOrder_StockReservationFails() {
        OrderCreateRequest request = OrderCreateRequest.builder()
                .shippingAddressId(1L)
                .paymentMethod(PaymentMethod.WALLET)
                .items(List.of(OrderCreateRequest.OrderItemRequest.builder().productId(1L).quantity(2).build()))
                .build();

        when(profileClient.getAddressById(1L)).thenReturn(sampleAddress);
        when(productClient.getProductById(1L)).thenReturn(sampleProduct);

        Order savedOrder = Order.builder()
                .id(100L)
                .orderNumber("ORD-12345678")
                .customerId(3L)
                .status(OrderStatus.CREATED)
                .items(new ArrayList<>())
                .build();

        when(orderRepository.save(any(Order.class))).thenReturn(savedOrder);
        when(inventoryClient.reserveStock(any())).thenReturn(StockReservationResponse.builder().orderId(100L).successful(false).message("Out of stock").build());

        assertThrows(BadRequestException.class, () -> orderService.createOrder(request, 3L, "customer1", "customer1@test.com"));
        verify(paymentClient, never()).initiatePayment(any());
    }

    @Test
    @DisplayName("Create Order Saga - Payment Fails - Compensates Stock and Cancels Order")
    void testCreateOrder_PaymentFails_CompensatesInventory() {
        OrderCreateRequest request = OrderCreateRequest.builder()
                .shippingAddressId(1L)
                .paymentMethod(PaymentMethod.WALLET)
                .items(List.of(OrderCreateRequest.OrderItemRequest.builder().productId(1L).quantity(2).build()))
                .build();

        when(profileClient.getAddressById(1L)).thenReturn(sampleAddress);
        when(productClient.getProductById(1L)).thenReturn(sampleProduct);

        Order savedOrder = Order.builder()
                .id(100L)
                .orderNumber("ORD-12345678")
                .customerId(3L)
                .status(OrderStatus.CREATED)
                .items(new ArrayList<>())
                .build();

        when(orderRepository.save(any(Order.class))).thenReturn(savedOrder);
        when(inventoryClient.reserveStock(any())).thenReturn(StockReservationResponse.builder().orderId(100L).successful(true).build());
        when(paymentClient.initiatePayment(any())).thenReturn(PaymentDto.builder().id(50L).status(PaymentStatus.FAILED).build());

        assertThrows(BadRequestException.class, () -> orderService.createOrder(request, 3L, "customer1", "customer1@test.com"));
        verify(inventoryClient, times(1)).releaseStock(any());
    }

    @Test
    @DisplayName("Cancel Order - Customer Cancels Confirmed Order with Wallet Refund")
    void testCancelOrder_Customer_Success() {
        Order order = Order.builder()
                .id(100L)
                .orderNumber("ORD-12345678")
                .customerId(3L)
                .status(OrderStatus.CONFIRMED)
                .paymentMethod(PaymentMethod.WALLET)
                .totalAmount(new BigDecimal("100.00"))
                .items(new ArrayList<>())
                .build();

        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenReturn(order);
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(PaymentDto.builder().id(500L).status(PaymentStatus.SUCCESS).build());
        when(paymentClient.refundPayment(eq(500L), any(), any())).thenReturn(RefundDto.builder().id(1L).status(RefundStatus.SUCCESS).build());

        OrderCancelRequest cancelReq = OrderCancelRequest.builder().reason("Changed mind").build();
        OrderDto result = orderService.cancelOrder(100L, cancelReq, 3L, UserRole.CUSTOMER);

        assertNotNull(result);
        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        org.mockito.ArgumentCaptor<String> proof = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(paymentClient, times(1)).refundPayment(eq(500L), any(), proof.capture());
        assertTrue(com.eshoppingzone.order.security.CancellationRefundProof.valid("test-refund-signing-secret-at-least-32-characters", proof.getValue(), 500L, 100L, 3L, new BigDecimal("100"), java.time.Instant.now()));
        assertFalse(com.eshoppingzone.order.security.CancellationRefundProof.valid("test-refund-signing-secret-at-least-32-characters", proof.getValue(), 500L, 101L, 3L, new BigDecimal("100"), java.time.Instant.now()));
        verify(inventoryClient, times(1)).releaseStock(any());
        verify(rabbitTemplate, times(1)).convertAndSend(any(), eq("order.cancelled"), any(Object.class));
    }

    @Test
    void testCancelOrder_ProcessingWalletOrderRefundsPayment() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .paymentMethod(PaymentMethod.WALLET).totalAmount(new BigDecimal("100.00"))
                .items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenReturn(order);
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(PaymentDto.builder().id(500L).status(PaymentStatus.SUCCESS).build());
        when(paymentClient.refundPayment(eq(500L), any(), any())).thenReturn(RefundDto.builder().status(RefundStatus.SUCCESS).build());

        assertEquals(OrderStatus.CANCELLED, orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER).getStatus());
        verify(paymentClient).refundPayment(eq(500L), any(), any());
    }

    @Test
    void testCancelOrder_UnconfirmedRefundPreservesOrder() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.READY_FOR_PICKUP)
                .paymentMethod(PaymentMethod.WALLET).totalAmount(new BigDecimal("100.00"))
                .items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(PaymentDto.builder().id(500L).status(PaymentStatus.SUCCESS).build());
        when(paymentClient.refundPayment(eq(500L), any(), any())).thenReturn(RefundDto.builder().status(RefundStatus.PENDING).build());

        assertThrows(BadRequestException.class, () -> orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER));

        assertEquals(OrderStatus.READY_FOR_PICKUP, order.getStatus());
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(inventoryClient, rabbitTemplate);
    }

    @Test
    void testCancelOrder_MissingPaymentPreservesOrder() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.CONFIRMED)
                .paymentMethod(PaymentMethod.WALLET).items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));

        assertThrows(BadRequestException.class, () -> orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        verify(paymentClient, never()).refundPayment(any(), any(), any());
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(inventoryClient, rabbitTemplate);
    }

    @Test
    void testCancelOrder_AlreadyRefundedPaymentAllowsRetryWithoutDuplicateRefund() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.PROCESSING)
                .paymentMethod(PaymentMethod.WALLET).items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenReturn(order);
        when(paymentClient.getPaymentByOrderId(100L)).thenReturn(PaymentDto.builder().id(500L).status(PaymentStatus.REFUNDED).build());

        assertEquals(OrderStatus.CANCELLED, orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER).getStatus());

        verify(paymentClient, never()).refundPayment(any(), any(), any());
    }

    @Test
    void testCancelOrder_StockReleaseFailureDoesNotReportCancellation() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.CONFIRMED)
                .paymentMethod(PaymentMethod.COD).items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        doThrow(new IllegalStateException("Inventory unavailable")).when(inventoryClient).releaseStock(any());

        assertThrows(BadRequestException.class, () -> orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER));

        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    void testCancelOrder_BrokerFailureDoesNotReportSuccess() {
        Order order = Order.builder().id(100L).customerId(3L).status(OrderStatus.CONFIRMED)
                .paymentMethod(PaymentMethod.COD).items(new ArrayList<>()).build();
        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));
        when(orderRepository.save(any(Order.class))).thenReturn(order);
        doThrow(new IllegalStateException("Broker unavailable")).when(rabbitTemplate)
                .convertAndSend(any(), eq("order.cancelled"), any(Object.class));

        assertThrows(BadRequestException.class, () -> orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER));
    }

    @Test
    @DisplayName("Cancel Order - Delivered Order Cannot Be Cancelled")
    void testCancelOrder_Delivered_ThrowsBadRequest() {
        Order order = Order.builder()
                .id(100L)
                .customerId(3L)
                .status(OrderStatus.DELIVERED)
                .build();

        when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));

        assertThrows(BadRequestException.class, () -> orderService.cancelOrder(100L, null, 3L, UserRole.CUSTOMER));
    }

    @Test
    @DisplayName("Get Order By ID - Customer Accessing Other Customer's Order Throws Forbidden")
    void testGetOrderById_Forbidden() {
        Order order = Order.builder()
                .id(100L)
                .customerId(3L)
                .status(OrderStatus.CONFIRMED)
                .build();

        when(orderRepository.findById(100L)).thenReturn(Optional.of(order));

        assertThrows(ForbiddenException.class, () -> orderService.getOrderById(100L, 999L, UserRole.CUSTOMER));
    }

    @Test
    void testLateDeliveryEventCannotReopenTerminalOrder() {
        for (OrderStatus terminal : List.of(OrderStatus.CANCELLED, OrderStatus.REFUNDED, OrderStatus.DELIVERED, OrderStatus.FAILED)) {
            Order order = Order.builder().id(100L).status(terminal).build();
            when(orderRepository.findByIdForUpdate(100L)).thenReturn(Optional.of(order));

            orderService.updateOrderStatusFromDelivery(100L, OrderStatus.SHIPPED);

            assertEquals(terminal, order.getStatus());
        }
        verify(orderRepository, never()).save(any());
    }

    @Test void checkoutRejectsUnconfiguredOnlinePaymentsBeforeMutatingAnything(){
        var request=OrderCreateRequest.builder().paymentMethod(PaymentMethod.UPI).shippingAddressId(1L).build();
        assertThrows(BadRequestException.class,()->orderService.createOrder(request,3L,"buyer","buyer@example.invalid"));
        verifyNoInteractions(profileClient,productClient,inventoryClient,paymentClient,orderRepository);
    }
    @Test void checkoutCannotUseASuppliedSnapshotToBypassSavedAddressOwnership(){
        var request=OrderCreateRequest.builder().paymentMethod(PaymentMethod.WALLET).shippingAddressId(99L).shippingAddressSnapshot("Forged address").build();
        when(profileClient.getAddressById(99L)).thenThrow(new IllegalStateException("Address belongs to another account"));
        assertThrows(BadRequestException.class,()->orderService.createOrder(request,3L,"buyer","buyer@example.invalid"));
        verifyNoInteractions(productClient,inventoryClient,paymentClient,orderRepository);
    }
}
