package com.eshoppingzone.notification.service;

import com.eshoppingzone.notification.enums.NotificationChannel;
import com.eshoppingzone.notification.enums.NotificationStatus;
import com.eshoppingzone.notification.enums.UserRole;
import com.eshoppingzone.notification.event.OrderConfirmedEvent;
import com.eshoppingzone.notification.event.PasswordResetRequestedEvent;
import com.eshoppingzone.notification.event.UserRegisteredEvent;
import com.eshoppingzone.notification.consumer.NotificationConsumer;
import com.eshoppingzone.notification.dto.NotificationDto;
import com.eshoppingzone.notification.dto.SendNotificationRequest;
import com.eshoppingzone.notification.entity.Notification;
import com.eshoppingzone.notification.repository.NotificationRepository;
import com.eshoppingzone.notification.service.impl.NotificationServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {
    @Test void reversePickupNotifiesOnlyActualParticipantsAndIgnoresRetriedMessages() {
        NotificationService notifications = mock(NotificationService.class);
        var receipts = mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class);
        NotificationConsumer consumer = new NotificationConsumer(notifications, receipts);
        var event = com.eshoppingzone.notification.event.ReturnPickupStatusChangedEvent.builder()
                .eventId("pickup-retry").orderId(10L).customerId(5L).merchantId(8L).deliveryAgentId(4L).status("PICKED_UP").build();
        when(receipts.existsById("ReturnPickupStatusChangedEvent:pickup-retry")).thenReturn(false, true);
        consumer.handleReturnPickupStatusChanged(event);
        consumer.handleReturnPickupStatusChanged(event);
        for (Long participant : java.util.List.of(5L, 8L, 4L)) verify(notifications).createAndSend(eq(""), eq(participant),
                eq("Return for order #10"), eq("Return pickup status: picked up. "), eq(NotificationChannel.IN_APP), eq("ORDER_RETURN_PICKUP"));
        verifyNoMoreInteractions(notifications);
    }

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private EmailService emailService;

    @InjectMocks
    private NotificationServiceImpl notificationService;

    @Test
    @DisplayName("Send Custom Notification - Success")
    void testSendNotification_Success() {
        SendNotificationRequest request = SendNotificationRequest.builder()
                .recipientEmail("user@example.com")
                .recipientUserId(5L)
                .subject("Test Subject")
                .content("Test Content")
                .channel(NotificationChannel.EMAIL)
                .build();

        Notification saved = Notification.builder()
                .id(1L)
                .recipientEmail("user@example.com")
                .recipientUserId(5L)
                .subject("Test Subject")
                .content("Test Content")
                .channel(NotificationChannel.EMAIL)
                .status(NotificationStatus.SENT)
                .sentAt(Instant.now())
                .createdAt(Instant.now())
                .build();

        when(notificationRepository.save(any(Notification.class))).thenReturn(saved);

        NotificationDto dto = notificationService.sendNotification(request);

        assertNotNull(dto);
        assertEquals(NotificationStatus.SENT, dto.getStatus());
        verify(emailService, times(1)).sendEmail(eq("user@example.com"), eq("Test Subject"), eq("Test Content"));
    }

    @Test
    @DisplayName("Create and Send Notification via Template - Success")
    void testCreateAndSend_Success() {
        Notification saved = Notification.builder()
                .id(2L)
                .recipientEmail("test@example.com")
                .recipientUserId(10L)
                .subject("Welcome")
                .content("Welcome body")
                .channel(NotificationChannel.EMAIL)
                .status(NotificationStatus.SENT)
                .templateName("USER_REGISTERED")
                .build();

        when(notificationRepository.save(any(Notification.class))).thenReturn(saved);

        notificationService.createAndSend("test@example.com", 10L, "Welcome", "Welcome body", NotificationChannel.EMAIL, "USER_REGISTERED");

        verify(emailService, times(1)).sendEmail(eq("test@example.com"), eq("Welcome"), eq("Welcome body"));
    }

    @Test
    @DisplayName("Notification Consumer - Handle UserRegisteredEvent")
    void testConsumer_UserRegisteredEvent() {
        NotificationService mockNotifService = mock(NotificationService.class);
        NotificationConsumer consumer = new NotificationConsumer(mockNotifService, mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));

        UserRegisteredEvent event = UserRegisteredEvent.builder()
                .userId(1L)
                .username("john")
                .email("john@example.com")
                .role(UserRole.CUSTOMER)
                .build();

        consumer.handleUserRegistered(event);

        verify(mockNotifService, times(1)).createAndSend(
                eq(""),
                eq(1L),
                eq("Welcome to EShopping Zone, john!"),
                contains("john@example.com"),
                eq(NotificationChannel.IN_APP),
                eq("USER_REGISTERED")
        );
    }

    @Test
    @DisplayName("Notification Consumer - Handle PasswordResetRequestedEvent")
    void testConsumer_PasswordResetRequestedEvent() {
        NotificationService mockNotifService = mock(NotificationService.class);
        NotificationConsumer consumer = new NotificationConsumer(mockNotifService, mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));

        PasswordResetRequestedEvent event = PasswordResetRequestedEvent.builder()
                .userId(2L)
                .email("alex@example.com")
                .resetToken("sample-reset-token")
                .resetUrl("http://localhost:4200/reset-password?token=sample-reset-token")
                .build();

        consumer.handlePasswordResetRequested(event);

        verify(mockNotifService, times(1)).createAndSend(
                eq("alex@example.com"),
                eq(2L),
                eq("Security Verification: Password Reset Request"),
                contains("sample-reset-token"),
                eq(NotificationChannel.EMAIL),
                eq("PASSWORD_RESET_REQUEST")
        );
    }

    @Test
    @DisplayName("Notification Consumer - Handle OrderConfirmedEvent")
    void testConsumer_OrderConfirmedEvent() {
        NotificationService mockNotifService = mock(NotificationService.class);
        NotificationConsumer consumer = new NotificationConsumer(mockNotifService, mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));

        OrderConfirmedEvent event = OrderConfirmedEvent.builder()
                .orderId(10L)
                .orderNumber("ORD-987654")
                .customerId(3L)
                .customerEmail("customer3@eshoppingzone.com")
                .totalAmount(new BigDecimal("150.00"))
                .build();

        consumer.handleOrderConfirmed(event);

        verify(mockNotifService, times(1)).createAndSend(
                eq(""),
                eq(3L),
                eq("Order confirmed: #ORD-987654"),
                contains("ORD-987654"),
                eq(NotificationChannel.IN_APP),
                eq("ORDER_CONFIRMED")
        );
    }

    @Test
    void markAsReadOnlyUpdatesTheAuthenticatedRecipientsRecord() {
        Notification notification = Notification.builder().id(20L).recipientUserId(7L).read(false).build();
        when(notificationRepository.findByIdAndRecipientUserId(20L, 7L)).thenReturn(java.util.Optional.of(notification));
        when(notificationRepository.save(notification)).thenReturn(notification);

        assertTrue(notificationService.markAsRead(7L, 20L).isRead());
        verify(notificationRepository).findByIdAndRecipientUserId(20L, 7L);
    }

    @Test
    void anotherUsersNotificationCannotBeMarkedAsRead() {
        when(notificationRepository.findByIdAndRecipientUserId(20L, 8L)).thenReturn(java.util.Optional.empty());
        assertThrows(com.eshoppingzone.notification.exception.ResourceNotFoundException.class,
                () -> notificationService.markAsRead(8L, 20L));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void markAllAsReadScopesTheUpdateToCurrentUser() {
        notificationService.markAllAsRead(7L);
        verify(notificationRepository).markAllRead(7L);
    }

    @Test
    void merchantOrderAlertsContainOnlyThatMerchantsProductsAndAreInApp() {
        NotificationService service = mock(NotificationService.class);
        NotificationConsumer consumer = new NotificationConsumer(service, mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        OrderConfirmedEvent event = OrderConfirmedEvent.builder().orderId(55L).orderNumber("ORD-MERCHANT")
                .customerId(3L).totalAmount(new BigDecimal("300.00"))
                .items(java.util.List.of(
                        OrderConfirmedEvent.OrderItemSummary.builder().merchantId(7L).productName("Store Seven Item").quantity(2).build(),
                        OrderConfirmedEvent.OrderItemSummary.builder().merchantId(8L).productName("Other Store Item").quantity(1).build()))
                .build();
        consumer.handleOrderConfirmed(event);
        verify(service).createAndSend(eq(""), eq(7L), contains("ORD-MERCHANT"),
                argThat(content -> content.contains("Store Seven Item") && !content.contains("Other Store Item")),
                eq(NotificationChannel.IN_APP), eq("MERCHANT_ORDER_NEW"));
    }

    @Test void duplicateEventDoesNotCreateAnotherInboxNotification(){
        NotificationService service=mock(NotificationService.class);
        var receipts=mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class);
        when(receipts.existsById(anyString())).thenReturn(false,true);
        var consumer=new NotificationConsumer(service,receipts);
        var event=com.eshoppingzone.notification.event.PaymentSuccessEvent.builder().eventId("same-id").customerId(7L).amount(BigDecimal.TEN).orderId(40L).build();
        consumer.handlePaymentSuccess(event);consumer.handlePaymentSuccess(event);
        verify(service,times(1)).createAndSend(eq(""),eq(7L),anyString(),anyString(),eq(NotificationChannel.IN_APP),eq("PAYMENT_SUCCESS"));
        verify(receipts,times(1)).saveAndFlush(any());
    }
    @Test void pendingPartnerNotifiesActualAdminsWithoutHardcodedCustomerId(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleUserRegistered(UserRegisteredEvent.builder().userId(77L).username("store").email("store@example.invalid").role(UserRole.MERCHANT).enabled(false).adminIds(java.util.List.of(3L,10L)).build());
        verify(service).createAndSend(eq(""),eq(77L),anyString(),contains("pending"),eq(NotificationChannel.IN_APP),eq("USER_REGISTERED"));
        verify(service).createAndSend(eq(""),eq(3L),anyString(),anyString(),eq(NotificationChannel.IN_APP),eq("PARTNER_APPROVAL_REQUIRED"));
        verify(service).createAndSend(eq(""),eq(10L),anyString(),anyString(),eq(NotificationChannel.IN_APP),eq("PARTNER_APPROVAL_REQUIRED"));
        verify(service,never()).createAndSend(anyString(),eq(1L),anyString(),anyString(),any(),anyString());
    }
    @Test void cancellationProducesCancellationAlertsForCustomerAndOwningMerchants(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleOrderCancelled(com.eshoppingzone.notification.event.OrderCancelledEvent.builder().customerId(7L).orderNumber("ORD-CANCEL").merchantIds(java.util.List.of(20L)).build());
        verify(service).createAndSend(eq(""),eq(7L),contains("cancelled"),anyString(),eq(NotificationChannel.IN_APP),eq("ORDER_CANCELLED"));
        verify(service).createAndSend(eq(""),eq(20L),contains("cancelled"),anyString(),eq(NotificationChannel.IN_APP),eq("MERCHANT_ORDER_CANCELLED"));
    }
    @Test void courierLifecycleNotifiesCustomerMerchantAndAssignedCourierOnly(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleDeliveryStatusChanged(com.eshoppingzone.notification.event.DeliveryStatusChangedEvent.builder().customerId(7L).merchantId(20L).deliveryAgentId(4L).orderId(50L).newStatus(com.eshoppingzone.notification.enums.DeliveryStatus.DELIVERED).build());
        for(Long id:java.util.List.of(7L,20L,4L))verify(service).createAndSend(eq(""),eq(id),anyString(),anyString(),eq(NotificationChannel.IN_APP),eq("ORDER_DELIVERED"));
        verifyNoMoreInteractions(service);
    }
    @Test void cashConfirmationDoesNotClaimPaymentWasSettled(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleOrderConfirmed(OrderConfirmedEvent.builder().customerId(7L).orderNumber("COD-1").totalAmount(BigDecimal.TEN).paymentMethod(com.eshoppingzone.notification.enums.PaymentMethod.COD).build());
        verify(service).createAndSend(eq(""),eq(7L),anyString(),contains("due on delivery"),eq(NotificationChannel.IN_APP),eq("ORDER_CONFIRMED"));
    }
    @Test void lowStockAlertsGoToTheProductMerchant(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleLowStock(com.eshoppingzone.notification.event.LowStockEvent.builder().productId(5L).merchantId(20L).availableStock(2).threshold(3).build());
        verify(service).createAndSend(eq(""),eq(20L),anyString(),contains("2"),eq(NotificationChannel.IN_APP),eq("LOW_STOCK_ALERT"));
    }
    @Test void unsupportedNotificationChannelCannotReportSuccess(){
        assertThrows(com.eshoppingzone.notification.exception.BadRequestException.class,()->notificationService.sendNotification(SendNotificationRequest.builder().recipientUserId(7L).channel(NotificationChannel.SMS).build()));
        verifyNoInteractions(notificationRepository,emailService);
    }

    @Test void newAvailabilityNotifiesOnlyRealActiveCourierRecipients(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleDeliveryStatusChanged(com.eshoppingzone.notification.event.DeliveryStatusChangedEvent.builder().customerId(7L).merchantId(20L).orderId(50L).newStatus(com.eshoppingzone.notification.enums.DeliveryStatus.AVAILABLE).availableAgentIds(java.util.List.of(4L,4L,9L)).build());
        for(Long id:java.util.List.of(4L,9L))verify(service,times(1)).createAndSend(eq(""),eq(id),anyString(),contains("50"),eq(NotificationChannel.IN_APP),eq("DELIVERY_AVAILABLE"));
    }
    @Test void walletCreditGoesToItsOwnerAndUsesWalletFilterType(){
        var service=mock(NotificationService.class);var consumer=new NotificationConsumer(service,mock(com.eshoppingzone.notification.repository.NotificationEventReceiptRepository.class));
        consumer.handleWalletTopUp(com.eshoppingzone.notification.event.WalletTopUpEvent.builder().userId(7L).amount(BigDecimal.TEN).build());
        verify(service).createAndSend(eq(""),eq(7L),anyString(),contains("10"),eq(NotificationChannel.IN_APP),eq("WALLET_TOPUP"));
    }
}
