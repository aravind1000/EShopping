package com.eshoppingzone.payment.service;

import com.eshoppingzone.payment.dto.CodCollectRequest;
import com.eshoppingzone.payment.dto.PaymentDto;
import com.eshoppingzone.payment.dto.PaymentInitiateRequest;
import com.eshoppingzone.payment.dto.RefundDto;
import com.eshoppingzone.payment.dto.RefundRequest;
import com.eshoppingzone.payment.dto.InternalWalletTransferRequest;
import com.eshoppingzone.payment.dto.InternalWalletTransferResponse;
import com.eshoppingzone.payment.enums.PaymentMethod;
import com.eshoppingzone.payment.enums.PaymentStatus;
import com.eshoppingzone.payment.enums.RefundStatus;
import com.eshoppingzone.payment.enums.TransactionStatus;
import com.eshoppingzone.payment.exception.PaymentFailedException;
import com.eshoppingzone.payment.exception.BadRequestException;
import com.eshoppingzone.payment.client.WalletClient;
import com.eshoppingzone.payment.entity.Payment;
import com.eshoppingzone.payment.entity.Refund;
import com.eshoppingzone.payment.event.PaymentEventPublisher;
import com.eshoppingzone.payment.repository.PaymentRepository;
import com.eshoppingzone.payment.repository.RefundRepository;
import com.eshoppingzone.payment.service.impl.PaymentServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private RefundRepository refundRepository;

    @Mock
    private WalletClient walletClient;

    @Mock
    private PaymentEventPublisher eventPublisher;

    private PaymentServiceImpl paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentServiceImpl(paymentRepository, refundRepository, walletClient, eventPublisher);
        org.springframework.test.util.ReflectionTestUtils.setField(paymentService, "walletTransferSecret", "test-wallet-signing-secret-at-least-32-characters");
    }

    @Test
    @DisplayName("Create Wallet payment succeeds and marks payment SUCCESS")
    void createPayment_Wallet_Success() {
        PaymentInitiateRequest request = PaymentInitiateRequest.builder()
                .orderId(1001L)
                .customerId(100L)
                .amount(new BigDecimal("2500.00"))
                .paymentMethod(PaymentMethod.WALLET)
                .build();

        Payment payment = Payment.builder()
                .id(1L)
                .paymentReference("PAY-1001-12345")
                .orderId(1001L)
                .customerId(100L)
                .amount(new BigDecimal("2500.00"))
                .paymentMethod(PaymentMethod.WALLET)
                .status(PaymentStatus.INITIATED)
                .build();

        InternalWalletTransferResponse transferResponse = InternalWalletTransferResponse.builder()
                .successful(true)
                .status(TransactionStatus.SUCCESS)
                .build();

        when(paymentRepository.findByOrderIdForUpdate(1001L)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenReturn(payment);
        when(walletClient.transferCustomerToAdmin(any(InternalWalletTransferRequest.class))).thenReturn(transferResponse);

        PaymentDto result = paymentService.createPayment(request);

        assertNotNull(result);
        assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
        verify(eventPublisher, times(1)).publishPaymentSuccess(any());
    }

    @Test
    @DisplayName("Create Wallet payment with insufficient balance fails and publishes PaymentFailedEvent")
    void createPayment_Wallet_InsufficientBalance_ThrowsException() {
        PaymentInitiateRequest request = PaymentInitiateRequest.builder()
                .orderId(1002L)
                .customerId(100L)
                .amount(new BigDecimal("2500.00"))
                .paymentMethod(PaymentMethod.WALLET)
                .build();

        Payment payment = Payment.builder()
                .id(2L)
                .paymentReference("PAY-1002-12345")
                .orderId(1002L)
                .customerId(100L)
                .amount(new BigDecimal("2500.00"))
                .paymentMethod(PaymentMethod.WALLET)
                .status(PaymentStatus.INITIATED)
                .build();

        when(paymentRepository.findByOrderIdForUpdate(1002L)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenReturn(payment);
        when(walletClient.transferCustomerToAdmin(any())).thenThrow(new PaymentFailedException("Insufficient funds"));

        assertThrows(PaymentFailedException.class, () -> paymentService.createPayment(request));

        assertEquals(PaymentStatus.FAILED, payment.getStatus());
        verify(eventPublisher, times(1)).publishPaymentFailed(any());
    }

    @Test
    @DisplayName("Create COD payment marks status PENDING without debiting wallet")
    void createPayment_COD_Success() {
        PaymentInitiateRequest request = PaymentInitiateRequest.builder()
                .orderId(1003L)
                .customerId(100L)
                .amount(new BigDecimal("1500.00"))
                .paymentMethod(PaymentMethod.COD)
                .build();

        Payment payment = Payment.builder()
                .id(3L)
                .paymentReference("PAY-1003-12345")
                .orderId(1003L)
                .customerId(100L)
                .amount(new BigDecimal("1500.00"))
                .paymentMethod(PaymentMethod.COD)
                .status(PaymentStatus.PENDING)
                .build();

        when(paymentRepository.findByOrderIdForUpdate(1003L)).thenReturn(Optional.empty());
        when(paymentRepository.save(any(Payment.class))).thenReturn(payment);

        PaymentDto result = paymentService.createPayment(request);

        assertNotNull(result);
        assertEquals(PaymentStatus.PENDING, result.getStatus());
        verify(walletClient, never()).transferCustomerToAdmin(any());
        verify(eventPublisher, times(1)).publishPaymentInitiated(any());
    }

    @Test
    @DisplayName("COD cash collection confirms payment to SUCCESS and publishes event")
    void collectCodPayment_Success() {
        Payment payment = Payment.builder()
                .id(3L)
                .paymentReference("PAY-1003-12345")
                .orderId(1003L)
                .customerId(100L)
                .amount(new BigDecimal("1500.00"))
                .paymentMethod(PaymentMethod.COD)
                .status(PaymentStatus.PENDING)
                .build();

        CodCollectRequest request = CodCollectRequest.builder()
                .collectedAmount(new BigDecimal("1500.00"))
                .receiptNumber("REC-98765")
                .build();

        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any(Payment.class))).thenReturn(payment);

        PaymentDto result = paymentService.collectCodPayment(3L, request);

        assertNotNull(result);
        assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
        verify(eventPublisher, times(1)).publishPaymentSuccess(any());
    }

    @Test
    void collectCodPayment_RejectsIncorrectAmountsWithoutFundingEscrow() {
        Payment payment = Payment.builder().id(3L).orderId(1003L).customerId(100L)
                .amount(new BigDecimal("1500.00")).paymentMethod(PaymentMethod.COD)
                .status(PaymentStatus.PENDING).build();
        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(payment));

        for (BigDecimal amount : new BigDecimal[]{null, BigDecimal.ZERO, new BigDecimal("-1"),
                new BigDecimal("1499.99"), new BigDecimal("1500.01")}) {
            assertThrows(BadRequestException.class, () -> paymentService.collectCodPayment(3L,
                    CodCollectRequest.builder().collectedAmount(amount).build()));
        }
        assertEquals(PaymentStatus.PENDING, payment.getStatus());
        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(eventPublisher, walletClient);
    }

    @Test
    void collectCodPayment_RejectsCancelledPayment() {
        Payment payment = Payment.builder().id(3L).orderId(1003L).customerId(100L)
                .amount(new BigDecimal("1500.00")).paymentMethod(PaymentMethod.COD)
                .status(PaymentStatus.CANCELLED).build();
        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(payment));

        assertThrows(BadRequestException.class, () -> paymentService.collectCodPayment(3L,
                CodCollectRequest.builder().collectedAmount(new BigDecimal("1500.00")).build()));
        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(eventPublisher, walletClient);
    }

    @Test
    void collectCodPayment_RepeatedCollectionDoesNotPublishAnotherReceipt() {
        Payment payment = Payment.builder().id(3L).orderId(1003L).customerId(100L)
                .amount(new BigDecimal("1500.00")).paymentMethod(PaymentMethod.COD)
                .status(PaymentStatus.PENDING).build();
        when(paymentRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(payment));
        when(paymentRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        CodCollectRequest request = CodCollectRequest.builder().collectedAmount(new BigDecimal("1500.00")).build();

        assertEquals(PaymentStatus.SUCCESS, paymentService.collectCodPayment(3L, request).getStatus());
        assertEquals(PaymentStatus.SUCCESS, paymentService.collectCodPayment(3L, request).getStatus());

        verify(paymentRepository, times(1)).save(any());
        verify(eventPublisher, times(1)).publishPaymentSuccess(any());
    }

    @Test
    @DisplayName("Refund payment triggers wallet refund and marks payment REFUNDED")
    void refundPayment_Success() {
        Payment payment = Payment.builder()
                .id(1L)
                .paymentReference("PAY-1001-12345")
                .orderId(1001L)
                .customerId(100L)
                .amount(new BigDecimal("2500.00"))
                .paymentMethod(PaymentMethod.WALLET)
                .status(PaymentStatus.SUCCESS)
                .build();

        RefundRequest request = RefundRequest.builder()
                .amount(new BigDecimal("2500.00"))
                .reason("Customer cancelled order")
                .build();

        InternalWalletTransferResponse refundResponse = InternalWalletTransferResponse.builder()
                .successful(true)
                .status(TransactionStatus.SUCCESS)
                .build();

        when(paymentRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
        when(refundRepository.findByRefundReference(any())).thenReturn(Optional.empty());
        when(refundRepository.save(any(Refund.class))).thenAnswer(inv -> inv.getArgument(0));
        when(walletClient.transferAdminToCustomer(any())).thenReturn(refundResponse);

        RefundDto result = paymentService.refundPayment(1L, request);

        assertNotNull(result);
        assertEquals(RefundStatus.SUCCESS, result.getStatus());
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        verify(eventPublisher, times(1)).publishRefundCompleted(any());
    }

    @Test void unconfiguredPaymentCannotBeMarkedPaid(){
        assertThrows(BadRequestException.class,()->paymentService.createPayment(PaymentInitiateRequest.builder().orderId(10L).customerId(7L).amount(BigDecimal.TEN).paymentMethod(PaymentMethod.UPI).build()));
        verifyNoInteractions(paymentRepository,walletClient,eventPublisher);
    }
    @Test void genericConfirmationCannotForgeSuccessfulCashCollection(){
        when(paymentRepository.findById(10L)).thenReturn(Optional.of(Payment.builder().id(10L).status(PaymentStatus.PENDING).paymentMethod(PaymentMethod.COD).build()));
        assertThrows(BadRequestException.class,()->paymentService.confirmPayment(10L,new com.eshoppingzone.payment.dto.PaymentConfirmRequest()));
        verify(paymentRepository,never()).save(any());verifyNoInteractions(eventPublisher);
    }
    @Test void refundCannotExceedOrPartiallyBypassTheFundedPayment() {
        when(paymentRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(Payment.builder().id(1L).amount(new BigDecimal("100.00")).status(PaymentStatus.SUCCESS).paymentMethod(PaymentMethod.WALLET).build()));
        for(BigDecimal amount: java.util.List.of(new BigDecimal("10000"),new BigDecimal("99.99"),BigDecimal.ZERO))
            assertThrows(BadRequestException.class, () -> paymentService.refundPayment(1L, RefundRequest.builder().amount(amount).build()));
        verifyNoInteractions(walletClient,refundRepository,eventPublisher);
        verify(paymentRepository,never()).save(any());
    }

    @Test void paidCashReturnMakesRealWalletCreditAndRepeatedRefundReturnsSameRecord() {
        Payment payment = Payment.builder().id(1L).orderId(1001L).customerId(100L)
                .amount(new BigDecimal("460.00")).paymentMethod(PaymentMethod.COD).status(PaymentStatus.SUCCESS).build();
        when(paymentRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
        Refund[] saved = new Refund[1];
        when(refundRepository.findByRefundReference("REFUND-1-1001")).thenAnswer(call -> Optional.ofNullable(saved[0]));
        when(refundRepository.save(any())).thenAnswer(call -> saved[0] = call.getArgument(0));
        when(walletClient.transferAdminToCustomer(any())).thenReturn(InternalWalletTransferResponse.builder().successful(true).build());
        RefundRequest request = RefundRequest.builder().amount(new BigDecimal("460.00")).returnId(31L).build();

        assertEquals(RefundStatus.SUCCESS, paymentService.refundPayment(1L, request).getStatus());
        assertEquals(PaymentStatus.REFUNDED, payment.getStatus());
        assertEquals(RefundStatus.SUCCESS, paymentService.refundPayment(1L, request).getStatus());

        verify(walletClient, times(1)).transferAdminToCustomer(argThat(transfer -> transfer.getCustomerUserId().equals(100L)
                && transfer.getAmount().compareTo(payment.getAmount()) == 0 && transfer.getAuthorizationProof() != null));
        verify(eventPublisher, times(1)).publishRefundCompleted(any());
    }

    @Test void unsuccessfulWalletCreditCannotMarkCashRefundSuccessful() {
        Payment payment = Payment.builder().id(1L).orderId(1001L).customerId(100L)
                .amount(new BigDecimal("460.00")).paymentMethod(PaymentMethod.COD).status(PaymentStatus.SUCCESS).build();
        when(paymentRepository.findByIdForUpdate(1L)).thenReturn(Optional.of(payment));
        when(refundRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(walletClient.transferAdminToCustomer(any())).thenReturn(InternalWalletTransferResponse.builder().successful(false).build());

        assertThrows(PaymentFailedException.class, () -> paymentService.refundPayment(1L, RefundRequest.builder().amount(payment.getAmount()).build()));

        assertEquals(PaymentStatus.SUCCESS, payment.getStatus());
        verify(eventPublisher, never()).publishRefundCompleted(any());
    }

    @Test void pendingCashCheckoutRetryReusesItsPaymentWithoutDuplicatingFunding() {
        Payment payment = Payment.builder().id(1L).orderId(1001L).customerId(100L)
                .amount(new BigDecimal("460.00")).paymentMethod(PaymentMethod.COD).status(PaymentStatus.PENDING).build();
        when(paymentRepository.findByOrderIdForUpdate(1001L)).thenReturn(Optional.of(payment));

        assertEquals(1L, paymentService.createPayment(PaymentInitiateRequest.builder().orderId(1001L).customerId(100L)
                .amount(new BigDecimal("460.0")).paymentMethod(PaymentMethod.COD).build()).getId());

        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(walletClient, eventPublisher);
    }

    @Test void existingPaymentReferenceIsBoundToCustomerAmountAndMethod() {
        Payment payment = Payment.builder().id(1L).orderId(1001L).customerId(100L)
                .amount(new BigDecimal("460.00")).paymentMethod(PaymentMethod.COD).status(PaymentStatus.SUCCESS).build();
        when(paymentRepository.findByOrderIdForUpdate(1001L)).thenReturn(Optional.of(payment));
        for (PaymentInitiateRequest request : java.util.List.of(
                PaymentInitiateRequest.builder().orderId(1001L).customerId(101L).amount(payment.getAmount()).paymentMethod(PaymentMethod.COD).build(),
                PaymentInitiateRequest.builder().orderId(1001L).customerId(100L).amount(new BigDecimal("461")).paymentMethod(PaymentMethod.COD).build(),
                PaymentInitiateRequest.builder().orderId(1001L).customerId(100L).amount(payment.getAmount()).paymentMethod(PaymentMethod.WALLET).build())) {
            assertThrows(com.eshoppingzone.payment.exception.ConflictException.class, () -> paymentService.createPayment(request));
        }
        verify(paymentRepository, never()).save(any());
        verifyNoInteractions(walletClient, eventPublisher);
    }

}
