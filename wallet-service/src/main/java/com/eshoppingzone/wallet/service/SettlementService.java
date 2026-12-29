package com.eshoppingzone.wallet.service;

import com.eshoppingzone.wallet.dto.MerchantWalletDto;
import com.eshoppingzone.wallet.dto.PlatformCommissionSummaryDto;
import com.eshoppingzone.wallet.dto.SettlementDto;
import com.eshoppingzone.wallet.dto.WalletTransactionDto;
import com.eshoppingzone.wallet.enums.SettlementStatus;
import com.eshoppingzone.wallet.event.OrderConfirmedEvent;
import com.eshoppingzone.wallet.event.PaymentSuccessEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;

public interface SettlementService {

    List<SettlementDto> createSettlementsForOrder(Long orderId, String orderNumber, List<OrderConfirmedEvent.OrderItemSummary> items);

    List<SettlementDto> releaseSettlementsForOrder(Long orderId);
    void recordOrderDelivered(Long orderId);
    void recordCollectedPayment(PaymentSuccessEvent event);

    List<SettlementDto> cancelSettlementsForOrder(Long orderId, String reason);

    /** Reclaims paid earnings and pending allocations in the customer's refund transaction. */
    void reverseSettlementsForRefund(Long orderId, BigDecimal refundAmount);

    MerchantWalletDto getMerchantWallet(Long merchantId);

    Page<SettlementDto> getMerchantSettlements(Long merchantId, SettlementStatus status, Pageable pageable);

    Page<WalletTransactionDto> getMerchantTransactions(Long merchantId, Pageable pageable);

    Page<SettlementDto> getAdminSettlements(SettlementStatus status, Long merchantId, Long orderId, Pageable pageable);

    PlatformCommissionSummaryDto getAdminCommissionSummary();

    BigDecimal getConfiguredCommissionPercentage();

    int syncPreviousOrdersCommission();
}
