package com.eshoppingzone.wallet.service;

import com.eshoppingzone.wallet.dto.InternalWalletTransferRequest;
import com.eshoppingzone.wallet.entity.Settlement;
import com.eshoppingzone.wallet.entity.Wallet;
import com.eshoppingzone.wallet.entity.WalletTransaction;
import com.eshoppingzone.wallet.enums.SettlementStatus;
import com.eshoppingzone.wallet.enums.UserRole;
import com.eshoppingzone.wallet.enums.PaymentMethod;
import com.eshoppingzone.wallet.event.OrderConfirmedEvent;
import com.eshoppingzone.wallet.event.PaymentSuccessEvent;
import com.eshoppingzone.wallet.exception.BadRequestException;
import com.eshoppingzone.wallet.repository.SettlementRepository;
import com.eshoppingzone.wallet.repository.WalletRepository;
import com.eshoppingzone.wallet.repository.WalletTransactionRepository;
import com.eshoppingzone.wallet.service.impl.SettlementServiceImpl;
import com.eshoppingzone.wallet.service.impl.WalletServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderWalletLifecycleTest {
    private final WalletRepository wallets = mock(WalletRepository.class);
    private final WalletTransactionRepository transactions = mock(WalletTransactionRepository.class);
    private final SettlementRepository settlements = mock(SettlementRepository.class);
    private final Map<String, WalletTransaction> ledger = new HashMap<>();
    private final List<Settlement> orders = new ArrayList<>();
    private final Wallet customer = wallet(100L, UserRole.CUSTOMER, "5000.00");
    private final Wallet admin = wallet(0L, UserRole.ADMIN, "10000.00");
    private final Wallet merchant = wallet(2L, UserRole.MERCHANT, "0.00");
    private final SettlementServiceImpl earnings = new SettlementServiceImpl(settlements, wallets, transactions);
    private final WalletServiceImpl payments = new WalletServiceImpl(wallets, transactions, mock(org.springframework.context.ApplicationEventPublisher.class), earnings);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(earnings, "defaultCommissionPercentage", new BigDecimal("10.00"));
        when(wallets.findByUserId(anyLong())).thenAnswer(call -> {
            Long id = call.getArgument(0);
            return List.of(customer, admin, merchant).stream().filter(wallet -> wallet.getUserId().equals(id)).findFirst();
        });
        when(wallets.findAdminWallets()).thenReturn(List.of(admin));
        when(wallets.save(any(Wallet.class))).thenAnswer(call -> call.getArgument(0));
        when(transactions.findByTransactionReference(anyString())).thenAnswer(call -> Optional.ofNullable(ledger.get(call.getArgument(0))));
        when(transactions.save(any(WalletTransaction.class))).thenAnswer(call -> {
            WalletTransaction tx = call.getArgument(0);
            assertNull(ledger.putIfAbsent(tx.getTransactionReference(), tx), "Transaction reference must be unique");
            return tx;
        });
        when(settlements.findByOrderIdAndMerchantId(anyLong(), anyLong())).thenAnswer(call -> orders.stream()
                .filter(order -> order.getOrderId().equals(call.getArgument(0)) && order.getMerchantId().equals(call.getArgument(1))).findFirst());
        when(settlements.save(any(Settlement.class))).thenAnswer(call -> {
            Settlement settlement = call.getArgument(0);
            if (!orders.contains(settlement)) orders.add(settlement);
            return settlement;
        });
        when(settlements.findByOrderId(anyLong())).thenAnswer(call -> orders.stream()
                .filter(order -> order.getOrderId().equals(call.getArgument(0))).toList());
    }

    @Test
    void deliveredOrderConservesMoneyAndPaysMerchantOnce() {
        fundAndConfirm("2500.00", "2500.00");
        assertMoney("2500.00", customer.getBalance());
        assertMoney("0.00", merchant.getAvailableBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertConserved();

        earnings.recordOrderDelivered(10L);
        earnings.recordOrderDelivered(10L);

        assertMoney("2250.00", merchant.getBalance());
        assertMoney("10250.00", admin.getBalance());
        assertEquals(admin.getBalance(), admin.getAvailableBalance());
        assertMoney("0.00", merchant.getPendingBalance());
        assertConserved();
    }

    @Test
    void cancellationReturnsFullPaymentOnceAndLeavesNoMerchantCredit() {
        fundAndConfirm("460.00", "400.00");
        var refund = request("REFUND-10", "460.00");

        payments.transferAdminToCustomer(refund);
        payments.transferAdminToCustomer(refund);
        earnings.cancelSettlementsForOrder(10L, "Cancelled");
        earnings.cancelSettlementsForOrder(10L, "Duplicate cancellation");
        earnings.releaseSettlementsForOrder(10L);

        assertMoney("5000.00", customer.getBalance());
        assertEquals(customer.getBalance(), customer.getAvailableBalance());
        assertMoney("10000.00", admin.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertMoney("0.00", merchant.getBalance());
        assertMoney("0.00", merchant.getPendingBalance());
        assertMoney("0.00", admin.getPendingBalance());
        assertConserved();
    }

    @Test
    void deliveryFeeIsEarnedOnceWithoutCreatingMoney() {
        fundAndConfirm("460.00", "400.00");

        earnings.releaseSettlementsForOrder(10L);
        earnings.releaseSettlementsForOrder(10L);

        assertMoney("360.00", merchant.getBalance());
        assertMoney("10100.00", admin.getBalance());
        assertEquals(admin.getBalance(), admin.getAvailableBalance());
        assertConserved();
    }

    @Test
    void unfundedOrderLeavesSettlementPendingWithoutPayingFromOtherBalances() {
        confirm("400.00");

        assertThrows(BadRequestException.class, () -> earnings.releaseSettlementsForOrder(10L));

        assertEquals(SettlementStatus.PENDING, orders.get(0).getStatus());
        assertMoney("0.00", merchant.getBalance());
        assertMoney("10000.00", admin.getBalance());
        assertConserved();
    }

    @Test
    void lateDeliveryAfterRefundCannotPayMerchant() {
        fundAndConfirm("2500.00", "2500.00");
        payments.transferAdminToCustomer(request("REFUND-10", "2500.00"));

        earnings.releaseSettlementsForOrder(10L);

        assertEquals(SettlementStatus.CANCELLED, orders.get(0).getStatus());
        assertMoney("0.00", merchant.getBalance());
        assertConserved();
    }

    @Test
    void summaryAndCommissionSyncPreserveCustodialAndAvailableFunds() {
        fundAndConfirm("2500.00", "2500.00");
        when(settlements.sumPendingPlatformCommission()).thenReturn(new BigDecimal("250.00"));

        earnings.getAdminCommissionSummary();
        earnings.syncPreviousOrdersCommission();

        assertMoney("12500.00", admin.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertConserved();
    }

    @Test
    void deliveryLeavesOtherOrderEscrowAvailableForItsFullRefund() {
        fundAndConfirm("2500.00", "2500.00");
        payments.transferCustomerToAdmin(InternalWalletTransferRequest.builder().customerUserId(100L)
                .merchantId(2L).orderId(11L).transactionReference("ORDER-11").amount(new BigDecimal("500.00")).build());
        earnings.createSettlementsForOrder(11L, "ORD-11", List.of(OrderConfirmedEvent.OrderItemSummary.builder()
                .merchantId(2L).productId(2L).quantity(1).totalPrice(new BigDecimal("500.00")).build()));

        earnings.releaseSettlementsForOrder(10L);

        assertMoney("10750.00", admin.getBalance());
        assertMoney("10250.00", admin.getAvailableBalance());
        payments.transferAdminToCustomer(InternalWalletTransferRequest.builder().customerUserId(100L)
                .orderId(11L).transactionReference("REFUND-11").amount(new BigDecimal("500.00")).build());
        earnings.cancelSettlementsForOrder(11L, "Cancelled");

        assertMoney("2500.00", customer.getBalance());
        assertMoney("2250.00", merchant.getBalance());
        assertMoney("10250.00", admin.getBalance());
        assertEquals(admin.getBalance(), admin.getAvailableBalance());
        assertConserved();
    }

    @Test
    void missingEscrowCannotExposeCommissionAsSpendableFunds() {
        fundAndConfirm("2500.00", "2500.00");
        admin.setBalance(new BigDecimal("12250.00"));

        assertThrows(BadRequestException.class, () -> earnings.releaseSettlementsForOrder(10L));

        assertEquals(SettlementStatus.PENDING, orders.get(0).getStatus());
        assertMoney("0.00", merchant.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
    }

    @Test
    void collectedCashFundsEscrowOnceAndWaitsForDelivery() {
        confirm("400.00");

        earnings.recordCollectedPayment(cashPayment("460.00"));
        earnings.recordCollectedPayment(cashPayment("460.00"));

        assertMoney("10460.00", admin.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertMoney("0.00", merchant.getBalance());
        earnings.recordOrderDelivered(10L);
        earnings.recordOrderDelivered(10L);
        assertCollectedCashSettled();
    }

    @Test
    void collectedCashAfterDeliveryReleasesPendingSettlementOnce() {
        confirm("400.00");
        earnings.recordOrderDelivered(10L);
        assertEquals(SettlementStatus.PENDING, orders.get(0).getStatus());
        assertConserved();

        earnings.recordCollectedPayment(cashPayment("460.00"));
        earnings.recordCollectedPayment(cashPayment("460.00"));

        assertCollectedCashSettled();
    }

    @Test
    void delayedOrderConfirmationReconcilesPreviouslyCollectedAndDeliveredCash() {
        earnings.recordOrderDelivered(10L);
        earnings.recordCollectedPayment(cashPayment("460.00"));

        confirm("400.00");
        confirm("400.00");

        assertCollectedCashSettled();
    }

    @Test
    void walletSuccessEventDoesNotFundCustomerPaymentTwice() {
        fundAndConfirm("2500.00", "2500.00");

        earnings.recordCollectedPayment(PaymentSuccessEvent.builder().orderId(10L)
                .amount(new BigDecimal("2500.00")).paymentMethod(PaymentMethod.WALLET).build());

        assertMoney("12500.00", admin.getBalance());
        assertMoney("2500.00", customer.getBalance());
        assertConserved();
    }

    @Test
    void invalidCashReceiptCannotFundEscrow() {
        assertThrows(BadRequestException.class, () -> earnings.recordCollectedPayment(cashPayment("-1.00")));
        assertTrue(ledger.isEmpty());
        assertConserved();
    }

    @Test
    void deliveredWalletReturnReclaimsEarningsAndRefundsEntirePaymentOnce() {
        fundAndConfirm("460.00", "400.00");
        earnings.recordOrderDelivered(10L);

        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));
        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));
        earnings.recordOrderDelivered(10L);

        assertMoney("5000.00", customer.getBalance());
        assertMoney("0.00", merchant.getBalance());
        assertMoney("0.00", merchant.getAvailableBalance());
        assertMoney("0.00", merchant.getPendingBalance());
        assertMoney("10000.00", admin.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertEquals(SettlementStatus.REFUNDED, orders.get(0).getStatus());
        assertConserved();
    }

    @Test
    void paidCashReturnCreditsCustomerWalletAndReversesSettlementOnce() {
        confirm("400.00");
        earnings.recordCollectedPayment(cashPayment("460.00"));
        earnings.recordOrderDelivered(10L);

        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));
        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));
        earnings.recordCollectedPayment(cashPayment("460.00"));

        assertMoney("5460.00", customer.getBalance());
        assertMoney("0.00", merchant.getBalance());
        assertMoney("10000.00", admin.getBalance());
        assertEquals(admin.getBalance(), admin.getAvailableBalance());
        assertMoney("15460.00", customer.getBalance().add(admin.getBalance()).add(merchant.getBalance()));
        assertEquals(SettlementStatus.REFUNDED, orders.get(0).getStatus());
    }

    @Test
    void returnDoesNotSpendAnotherOrdersHeldEscrow() {
        fundAndConfirm("460.00", "400.00");
        payments.transferCustomerToAdmin(InternalWalletTransferRequest.builder().customerUserId(100L)
                .orderId(11L).transactionReference("ORDER-11").amount(new BigDecimal("500.00")).build());
        earnings.recordOrderDelivered(10L);

        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));

        assertMoney("4500.00", customer.getBalance());
        assertMoney("10500.00", admin.getBalance());
        assertMoney("10000.00", admin.getAvailableBalance());
        assertMoney("0.00", merchant.getBalance());
        assertConserved();
    }

    @Test
    void missingMerchantFundsPreventsReturnWithoutCreditingCustomer() {
        fundAndConfirm("460.00", "400.00");
        earnings.recordOrderDelivered(10L);
        merchant.setBalance(BigDecimal.ZERO);
        merchant.setAvailableBalance(BigDecimal.ZERO);
        BigDecimal customerBefore = customer.getBalance();
        BigDecimal adminBefore = admin.getBalance();

        assertThrows(BadRequestException.class, () -> payments.transferAdminToCustomer(request("REFUND-10", "460.00")));

        assertEquals(customerBefore, customer.getBalance());
        assertEquals(adminBefore, admin.getBalance());
        assertEquals(SettlementStatus.AVAILABLE, orders.get(0).getStatus());
        assertFalse(ledger.containsKey("REFUND-10-CUST-CREDIT"));
    }

    @Test
    void reusedRefundReferenceCannotCreditDifferentCustomerOrAmount() {
        fundAndConfirm("460.00", "400.00");
        payments.transferAdminToCustomer(request("REFUND-10", "460.00"));
        var otherCustomer = request("REFUND-10", "460.00");
        otherCustomer.setCustomerUserId(101L);

        assertThrows(com.eshoppingzone.wallet.exception.ConflictException.class, () -> payments.transferAdminToCustomer(otherCustomer));
        assertThrows(com.eshoppingzone.wallet.exception.ConflictException.class, () -> payments.transferAdminToCustomer(request("REFUND-10", "461.00")));
        assertConserved();
    }

    @Test
    void unrecordedCashFundingCannotCreateRefundCredit() {
        confirm("400.00");
        earnings.recordOrderDelivered(10L);
        assertThrows(BadRequestException.class, () -> payments.transferAdminToCustomer(request("REFUND-10", "460.00")));
        assertConserved();
        assertFalse(ledger.containsKey("REFUND-10-CUST-CREDIT"));
    }

    private PaymentSuccessEvent cashPayment(String amount) {
        return PaymentSuccessEvent.builder().orderId(10L).paymentId(1L).customerId(100L)
                .amount(new BigDecimal(amount)).paymentMethod(PaymentMethod.COD).build();
    }

    private void assertCollectedCashSettled() {
        assertMoney("5000.00", customer.getBalance());
        assertMoney("360.00", merchant.getBalance());
        assertMoney("10100.00", admin.getBalance());
        assertMoney("10100.00", admin.getAvailableBalance());
        assertMoney("15460.00", customer.getBalance().add(admin.getBalance()).add(merchant.getBalance()));
        assertEquals(SettlementStatus.AVAILABLE, orders.get(0).getStatus());
    }

    private void fundAndConfirm(String amount, String gross) {
        payments.transferCustomerToAdmin(request("ORDER-10", amount));
        payments.transferCustomerToAdmin(request("ORDER-10", amount));
        confirm(gross);
        confirm(gross);
    }

    private void confirm(String gross) {
        earnings.createSettlementsForOrder(10L, "ORD-10", List.of(OrderConfirmedEvent.OrderItemSummary.builder()
                .merchantId(2L).productId(1L).quantity(1).totalPrice(new BigDecimal(gross)).build()));
    }

    private InternalWalletTransferRequest request(String reference, String amount) {
        return InternalWalletTransferRequest.builder().customerUserId(100L).merchantId(2L)
                .orderId(10L).transactionReference(reference).amount(new BigDecimal(amount)).build();
    }

    private static Wallet wallet(Long userId, UserRole role, String amount) {
        return Wallet.builder().id(userId + 1).userId(userId).role(role)
                .balance(new BigDecimal(amount)).availableBalance(new BigDecimal(amount)).pendingBalance(BigDecimal.ZERO).build();
    }

    private void assertConserved() {
        assertMoney("15000.00", customer.getBalance().add(admin.getBalance()).add(merchant.getBalance()));
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
