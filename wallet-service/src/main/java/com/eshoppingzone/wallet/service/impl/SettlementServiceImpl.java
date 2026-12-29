package com.eshoppingzone.wallet.service.impl;

import com.eshoppingzone.wallet.dto.MerchantWalletDto;
import com.eshoppingzone.wallet.dto.PlatformCommissionSummaryDto;
import com.eshoppingzone.wallet.dto.SettlementDto;
import com.eshoppingzone.wallet.dto.WalletTransactionDto;
import com.eshoppingzone.wallet.entity.Settlement;
import com.eshoppingzone.wallet.entity.Wallet;
import com.eshoppingzone.wallet.entity.WalletTransaction;
import com.eshoppingzone.wallet.enums.SettlementStatus;
import com.eshoppingzone.wallet.enums.TransactionStatus;
import com.eshoppingzone.wallet.enums.TransactionType;
import com.eshoppingzone.wallet.enums.UserRole;
import com.eshoppingzone.wallet.enums.WalletStatus;
import com.eshoppingzone.wallet.enums.PaymentMethod;
import com.eshoppingzone.wallet.exception.BadRequestException;
import com.eshoppingzone.wallet.event.OrderConfirmedEvent;
import com.eshoppingzone.wallet.event.PaymentSuccessEvent;
import com.eshoppingzone.wallet.repository.SettlementRepository;
import com.eshoppingzone.wallet.repository.WalletRepository;
import com.eshoppingzone.wallet.repository.WalletTransactionRepository;
import com.eshoppingzone.wallet.service.SettlementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class SettlementServiceImpl implements SettlementService {

    private final SettlementRepository settlementRepository;
    private final WalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;

    @Value("${app.settlement.platform-commission-percentage:10.00}")
    private BigDecimal defaultCommissionPercentage;

    @Override
    @Transactional
    public List<SettlementDto> createSettlementsForOrder(Long orderId, String orderNumber, List<OrderConfirmedEvent.OrderItemSummary> items) {
        getOrCreateAdminWalletEntity(); // Serialize funding, settlement, and refunds on the custodian row.
        log.info("Calculating multi-merchant settlements for order: {} (ID: {}) with {} item(s)", orderNumber, orderId, items != null ? items.size() : 0);

        if (items == null || items.isEmpty()) {
            log.warn("No items provided for order {}. Cannot calculate merchant settlement.", orderId);
            return List.of();
        }

        // Group items by merchantId (defaulting to merchant 1 if unassigned)
        Map<Long, List<OrderConfirmedEvent.OrderItemSummary>> itemsByMerchant = items.stream()
                .collect(Collectors.groupingBy(i -> i.getMerchantId() != null ? i.getMerchantId() : 1L));

        List<Settlement> createdSettlements = new ArrayList<>();

        for (Map.Entry<Long, List<OrderConfirmedEvent.OrderItemSummary>> entry : itemsByMerchant.entrySet()) {
            Long merchantId = entry.getKey();
            List<OrderConfirmedEvent.OrderItemSummary> merchantItems = entry.getValue();

            // Calculate total gross amount for this merchant using order item snapshots
            BigDecimal grossAmount = merchantItems.stream()
                    .map(i -> {
                        if (i.getTotalPrice() != null) {
                            return i.getTotalPrice();
                        } else if (i.getUnitPrice() != null && i.getQuantity() != null) {
                            return i.getUnitPrice().multiply(BigDecimal.valueOf(i.getQuantity()));
                        }
                        return BigDecimal.ZERO;
                    })
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);

            // Idempotency check: Check if settlement already exists for this order & merchant
            Optional<Settlement> existingOpt = settlementRepository.findByOrderIdAndMerchantId(orderId, merchantId);
            if (existingOpt.isPresent()) {
                log.info("Settlement already exists for order {} and merchant {}. Skipping duplicate creation.", orderId, merchantId);
                createdSettlements.add(existingOpt.get());
                continue;
            }

            BigDecimal commissionPercentage = getConfiguredCommissionPercentage();
            BigDecimal platformCommission = grossAmount.multiply(commissionPercentage)
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            BigDecimal merchantAmount = grossAmount.subtract(platformCommission)
                    .setScale(2, RoundingMode.HALF_UP);

            log.info("Order {}: Merchant {} Gross = ₹{}, Platform Comm ({}%) = ₹{}, Merchant Net = ₹{}",
                    orderNumber, merchantId, grossAmount, commissionPercentage, platformCommission, merchantAmount);

            // Create and persist Settlement
            Settlement settlement = Settlement.builder()
                    .orderId(orderId)
                    .orderNumber(orderNumber)
                    .merchantId(merchantId)
                    .grossAmount(grossAmount)
                    .commissionPercentage(commissionPercentage)
                    .platformCommission(platformCommission)
                    .merchantAmount(merchantAmount)
                    .status(SettlementStatus.PENDING)
                    .build();

            Settlement savedSettlement = settlementRepository.save(settlement);
            createdSettlements.add(savedSettlement);

            // Credit Merchant's PENDING balance
            Wallet merchantWallet = getOrCreateMerchantWalletEntity(merchantId);
            BigDecimal currentPending = merchantWallet.getPendingBalance() != null ? merchantWallet.getPendingBalance() : BigDecimal.ZERO;
            merchantWallet.setPendingBalance(currentPending.add(merchantAmount));
            Wallet savedWallet = walletRepository.save(merchantWallet);

            // Credit Admin's PENDING commission balance
            Wallet adminWallet = getOrCreateAdminWalletEntity();
            BigDecimal adminPending = adminWallet.getPendingBalance() != null ? adminWallet.getPendingBalance() : BigDecimal.ZERO;
            adminWallet.setPendingBalance(adminPending.add(platformCommission));
            walletRepository.save(adminWallet);

            // Record transaction ledger entry for merchant
            String txRef = "SETTLE-" + orderId + "-M" + merchantId + "-PENDING";
            if (transactionRepository.findByTransactionReference(txRef).isEmpty()) {
                WalletTransaction pendingTx = WalletTransaction.builder()
                        .transactionReference(txRef)
                        .wallet(savedWallet)
                        .userId(merchantId)
                        .transactionType(TransactionType.CREDIT)
                        .amount(merchantAmount)
                        .balanceAfter(savedWallet.getAvailableBalance())
                        .status(TransactionStatus.PENDING)
                        .description(String.format("Pending settlement for Order #%s (Gross: ₹%s, Platform Fee: ₹%s)",
                                orderNumber, grossAmount, platformCommission))
                        .sourceParty("PLATFORM_ESCROW")
                        .destinationParty("MERCHANT_PENDING_WALLET_" + merchantId)
                        .build();
                transactionRepository.save(pendingTx);
            }

            // Record transaction ledger entry for admin pending commission
            String adminTxRef = "COMM-" + orderId + "-M" + merchantId + "-PENDING";
            if (transactionRepository.findByTransactionReference(adminTxRef).isEmpty()) {
                WalletTransaction adminTx = WalletTransaction.builder()
                        .transactionReference(adminTxRef)
                        .wallet(adminWallet)
                        .userId(adminWallet.getUserId())
                        .transactionType(TransactionType.CREDIT)
                        .amount(platformCommission)
                        .balanceAfter(adminWallet.getAvailableBalance())
                        .status(TransactionStatus.PENDING)
                        .description(String.format("10%% Platform Commission pending for Order #%s (Gross: ₹%s)",
                                orderNumber, grossAmount))
                        .sourceParty("PLATFORM_ESCROW")
                        .destinationParty("PLATFORM_ADMIN_TREASURY")
                        .build();
                transactionRepository.save(adminTx);
            }
        }

        releaseWhenReady(orderId);
        return createdSettlements.stream().map(this::mapToDto).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void recordOrderDelivered(Long orderId) {
        getOrCreateAdminWalletEntity();
        String reference = "DELIVERY-" + orderId + "-DELIVERED";
        if (transactionRepository.findByTransactionReference(reference).isEmpty()) {
            Wallet custodian = getOrCreateAdminWalletEntity();
            transactionRepository.save(WalletTransaction.builder().transactionReference(reference)
                    .wallet(custodian).userId(custodian.getUserId()).transactionType(TransactionType.CREDIT)
                    .amount(BigDecimal.ZERO).balanceAfter(custodian.getBalance()).status(TransactionStatus.SUCCESS)
                    .description("Delivery confirmation received for order #" + orderId)
                    .sourceParty("DELIVERY_SERVICE").destinationParty("ORDER_SETTLEMENT").build());
        }
        releaseWhenReady(orderId);
    }

    @Override
    @Transactional
    public void recordCollectedPayment(PaymentSuccessEvent event) {
        if (event.getPaymentMethod() != PaymentMethod.COD && event.getPaymentMethod() != PaymentMethod.CASH_ON_DELIVERY) {
            return;
        }
        if (event.getOrderId() == null || event.getAmount() == null || event.getAmount().signum() <= 0) {
            throw new BadRequestException("Collected payment must include an order and a positive amount");
        }
        getOrCreateAdminWalletEntity();
        String reference = "ORDER-" + event.getOrderId() + "-ADMIN-CREDIT";
        Optional<WalletTransaction> existing = transactionRepository.findByTransactionReference(reference);
        if (existing.isEmpty()) {
            Wallet custodian = getOrCreateAdminWalletEntity();
            if (custodian.getAvailableBalance() == null) {
                custodian.setAvailableBalance(custodian.getBalance());
            }
            custodian.setBalance(custodian.getBalance().add(event.getAmount()));
            walletRepository.save(custodian);
            transactionRepository.save(WalletTransaction.builder().transactionReference(reference)
                    .wallet(custodian).userId(custodian.getUserId()).transactionType(TransactionType.CREDIT)
                    .amount(event.getAmount()).balanceAfter(custodian.getBalance()).status(TransactionStatus.SUCCESS)
                    .description("Collected cash funds escrow for order #" + event.getOrderId())
                    .sourceParty("CASH_COLLECTION").destinationParty("PLATFORM_ESCROW").build());
        } else if (existing.get().getAmount().compareTo(event.getAmount()) != 0) {
            throw new BadRequestException("Collected payment amount conflicts with existing order funding");
        }
        releaseWhenReady(event.getOrderId());
    }

    private void releaseWhenReady(Long orderId) {
        if (transactionRepository.findByTransactionReference("DELIVERY-" + orderId + "-DELIVERED").isPresent()
                && transactionRepository.findByTransactionReference("ORDER-" + orderId + "-ADMIN-CREDIT").isPresent()) {
            releaseSettlementsForOrder(orderId);
        }
    }

    @Override
    @Transactional
    public List<SettlementDto> releaseSettlementsForOrder(Long orderId) {
        getOrCreateAdminWalletEntity();
        log.info("Releasing pending settlements to AVAILABLE for order ID: {}", orderId);

        List<Settlement> orderSettlements = settlementRepository.findByOrderId(orderId);
        List<Settlement> pendingSettlements = orderSettlements.stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING)
                .collect(Collectors.toList());

        if (pendingSettlements.isEmpty()) {
            log.info("No PENDING settlements found to release for order ID: {}", orderId);
            return settlementRepository.findByOrderId(orderId).stream()
                    .map(this::mapToDto)
                    .collect(Collectors.toList());
        }

        if (transactionRepository.findByTransactionReference("REFUND-" + orderId + "-ADMIN-DEBIT").isPresent()) {
            return cancelSettlementsForOrder(orderId, "Payment has already been refunded");
        }
        WalletTransaction funding = transactionRepository.findByTransactionReference("ORDER-" + orderId + "-ADMIN-CREDIT")
                .filter(tx -> tx.getStatus() == TransactionStatus.SUCCESS)
                .filter(tx -> "PLATFORM_ESCROW".equals(tx.getDestinationParty()))
                .orElseThrow(() -> new BadRequestException("Settlement is pending until the order payment funds escrow"));
        BigDecimal totalGross = orderSettlements.stream().map(Settlement::getGrossAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (funding.getAmount().compareTo(totalGross) < 0) {
            throw new BadRequestException("Order escrow is insufficient for settlement");
        }
        Wallet custodian = getOrCreateAdminWalletEntity();
        BigDecimal deliveryFee = funding.getAmount().subtract(totalGross);
        BigDecimal requiredEscrow = pendingSettlements.stream().map(Settlement::getGrossAmount)
                .reduce(deliveryFee, BigDecimal::add);
        BigDecimal heldFunds = custodian.getBalance().subtract(custodian.getAvailableBalance() != null
                ? custodian.getAvailableBalance() : BigDecimal.ZERO);
        if (heldFunds.compareTo(requiredEscrow) < 0) {
            throw new BadRequestException("Order escrow funds are unavailable for settlement");
        }

        List<Settlement> updatedSettlements = new ArrayList<>();

        for (Settlement settlement : pendingSettlements) {
            settlement.setStatus(SettlementStatus.AVAILABLE);
            Settlement saved = settlementRepository.save(settlement);
            updatedSettlements.add(saved);

            Long merchantId = settlement.getMerchantId();
            BigDecimal merchantAmount = settlement.getMerchantAmount();

            Wallet merchantWallet = getOrCreateMerchantWalletEntity(merchantId);

            BigDecimal currentPending = merchantWallet.getPendingBalance() != null ? merchantWallet.getPendingBalance() : BigDecimal.ZERO;
            BigDecimal currentAvailable = merchantWallet.getAvailableBalance() != null ? merchantWallet.getAvailableBalance() : BigDecimal.ZERO;

            BigDecimal newPending = currentPending.subtract(merchantAmount);
            if (newPending.compareTo(BigDecimal.ZERO) < 0) {
                newPending = BigDecimal.ZERO;
            }

            BigDecimal newAvailable = currentAvailable.add(merchantAmount);

            merchantWallet.setPendingBalance(newPending);
            merchantWallet.setAvailableBalance(newAvailable);
            merchantWallet.setBalance(newAvailable); // Keep primary balance in sync with available balance
            Wallet savedWallet = walletRepository.save(merchantWallet);

            // Credit Admin's AVAILABLE commission balance
            BigDecimal platformCommission = settlement.getPlatformCommission() != null ? settlement.getPlatformCommission() : BigDecimal.ZERO;
            Wallet adminWallet = custodian;
            BigDecimal curAdminPending = adminWallet.getPendingBalance() != null ? adminWallet.getPendingBalance() : BigDecimal.ZERO;
            BigDecimal curAdminAvail = adminWallet.getAvailableBalance() != null ? adminWallet.getAvailableBalance() : (adminWallet.getBalance() != null ? adminWallet.getBalance() : BigDecimal.ZERO);

            BigDecimal newAdminPending = curAdminPending.subtract(platformCommission);
            if (newAdminPending.compareTo(BigDecimal.ZERO) < 0) {
                newAdminPending = BigDecimal.ZERO;
            }
            BigDecimal newAdminAvail = curAdminAvail.add(platformCommission);

            adminWallet.setPendingBalance(newAdminPending);
            adminWallet.setAvailableBalance(newAdminAvail);
            adminWallet.setBalance(adminWallet.getBalance().subtract(merchantAmount));
            walletRepository.save(adminWallet);

            transactionRepository.save(WalletTransaction.builder()
                    .transactionReference("ESCROW-" + orderId + "-M" + merchantId + "-DEBIT")
                    .wallet(adminWallet).userId(adminWallet.getUserId()).transactionType(TransactionType.DEBIT)
                    .amount(merchantAmount).balanceAfter(adminWallet.getBalance()).status(TransactionStatus.SUCCESS)
                    .description("Order escrow released to merchant for order #" + settlement.getOrderNumber())
                    .sourceParty("PLATFORM_ESCROW").destinationParty("MERCHANT_WALLET_" + merchantId).build());

            // Record available earnings release in transaction ledger
            String txRef = "SETTLE-" + orderId + "-M" + merchantId + "-AVAILABLE";
            if (transactionRepository.findByTransactionReference(txRef).isEmpty()) {
                WalletTransaction availableTx = WalletTransaction.builder()
                        .transactionReference(txRef)
                        .wallet(savedWallet)
                        .userId(merchantId)
                        .transactionType(TransactionType.CREDIT)
                        .amount(merchantAmount)
                        .balanceAfter(newAvailable)
                        .status(TransactionStatus.SUCCESS)
                        .description(String.format("Delivered order settlement credited for Order #%s", settlement.getOrderNumber()))
                        .sourceParty("MERCHANT_PENDING_WALLET_" + merchantId)
                        .destinationParty("MERCHANT_AVAILABLE_WALLET_" + merchantId)
                        .build();
                transactionRepository.save(availableTx);
            }

            // Record transaction ledger entry for admin earned commission
            String adminAvailTxRef = "COMM-" + orderId + "-M" + merchantId + "-AVAILABLE";
            if (transactionRepository.findByTransactionReference(adminAvailTxRef).isEmpty()) {
                WalletTransaction adminAvailTx = WalletTransaction.builder()
                        .transactionReference(adminAvailTxRef)
                        .wallet(adminWallet)
                        .userId(adminWallet.getUserId())
                        .transactionType(TransactionType.CREDIT)
                        .amount(platformCommission)
                        .balanceAfter(newAdminAvail)
                        .status(TransactionStatus.SUCCESS)
                        .description(String.format("10%% Platform Commission fee credited for delivered Order #%s", settlement.getOrderNumber()))
                        .sourceParty("PLATFORM_ESCROW")
                        .destinationParty("PLATFORM_ADMIN_TREASURY")
                        .build();
                transactionRepository.save(adminAvailTx);
            }

            log.info("Released settlement for Order #{}: Merchant {} available balance updated to ₹{}, Admin treasury updated to ₹{}",
                    settlement.getOrderNumber(), merchantId, newAvailable, newAdminAvail);
        }

        String feeReference = "SETTLE-" + orderId + "-DELIVERY-FEE";
        if (deliveryFee.signum() > 0 && transactionRepository.findByTransactionReference(feeReference).isEmpty()) {
            custodian.setAvailableBalance(custodian.getAvailableBalance().add(deliveryFee));
            walletRepository.save(custodian);
            transactionRepository.save(WalletTransaction.builder().transactionReference(feeReference)
                    .wallet(custodian).userId(custodian.getUserId()).transactionType(TransactionType.CREDIT)
                    .amount(deliveryFee).balanceAfter(custodian.getAvailableBalance()).status(TransactionStatus.SUCCESS)
                    .description("Delivery fee earned for order #" + orderId)
                    .sourceParty("PLATFORM_ESCROW").destinationParty("PLATFORM_ADMIN_TREASURY").build());
        }

        return updatedSettlements.stream().map(this::mapToDto).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public List<SettlementDto> cancelSettlementsForOrder(Long orderId, String reason) {
        getOrCreateAdminWalletEntity();
        log.info("Cancelling settlements for order ID: {}, reason: {}", orderId, reason);

        List<Settlement> pendingSettlements = settlementRepository.findByOrderId(orderId).stream()
                .filter(s -> s.getStatus() == SettlementStatus.PENDING)
                .collect(Collectors.toList());

        List<Settlement> cancelledSettlements = new ArrayList<>();

        for (Settlement settlement : pendingSettlements) {
            settlement.setStatus(SettlementStatus.CANCELLED);
            Settlement saved = settlementRepository.save(settlement);
            cancelledSettlements.add(saved);

            Long merchantId = settlement.getMerchantId();
            BigDecimal merchantAmount = settlement.getMerchantAmount();
            BigDecimal platformCommission = settlement.getPlatformCommission() != null ? settlement.getPlatformCommission() : BigDecimal.ZERO;

            Wallet merchantWallet = getOrCreateMerchantWalletEntity(merchantId);
            BigDecimal currentPending = merchantWallet.getPendingBalance() != null ? merchantWallet.getPendingBalance() : BigDecimal.ZERO;
            BigDecimal newPending = currentPending.subtract(merchantAmount);
            if (newPending.compareTo(BigDecimal.ZERO) < 0) {
                newPending = BigDecimal.ZERO;
            }

            merchantWallet.setPendingBalance(newPending);
            Wallet savedWallet = walletRepository.save(merchantWallet);

            // Revert Admin pending commission
            Wallet adminWallet = getOrCreateAdminWalletEntity();
            BigDecimal curAdminPending = adminWallet.getPendingBalance() != null ? adminWallet.getPendingBalance() : BigDecimal.ZERO;
            BigDecimal newAdminPending = curAdminPending.subtract(platformCommission);
            if (newAdminPending.compareTo(BigDecimal.ZERO) < 0) {
                newAdminPending = BigDecimal.ZERO;
            }
            adminWallet.setPendingBalance(newAdminPending);
            walletRepository.save(adminWallet);

            String txRef = "SETTLE-" + orderId + "-M" + merchantId + "-CANCELLED";
            if (transactionRepository.findByTransactionReference(txRef).isEmpty()) {
                WalletTransaction cancelTx = WalletTransaction.builder()
                        .transactionReference(txRef)
                        .wallet(savedWallet)
                        .userId(merchantId)
                        .transactionType(TransactionType.DEBIT)
                        .amount(merchantAmount)
                        .balanceAfter(savedWallet.getAvailableBalance())
                        .status(TransactionStatus.SUCCESS)
                        .description(String.format("Cancelled pending earnings for Order #%s: %s",
                                settlement.getOrderNumber(), reason != null ? reason : "Order Cancelled"))
                        .sourceParty("MERCHANT_PENDING_WALLET_" + merchantId)
                        .destinationParty("PLATFORM_REVERSAL")
                        .build();
                transactionRepository.save(cancelTx);
            }
        }

        return cancelledSettlements.stream().map(this::mapToDto).collect(Collectors.toList());
    }

    @Override
    @Transactional
    public void reverseSettlementsForRefund(Long orderId, BigDecimal refundAmount) {
        Wallet custodian = getOrCreateAdminWalletEntity();
        WalletTransaction funding = transactionRepository.findByTransactionReference("ORDER-" + orderId + "-ADMIN-CREDIT")
                .filter(tx -> tx.getStatus() == TransactionStatus.SUCCESS && "PLATFORM_ESCROW".equals(tx.getDestinationParty()))
                .orElseThrow(() -> new BadRequestException("Order payment funding is still pending. Retry the refund shortly."));
        if (funding.getAmount().compareTo(refundAmount) != 0) {
            throw new BadRequestException("Refund must match the full funded order amount");
        }
        List<Settlement> orderSettlements = settlementRepository.findByOrderId(orderId);
        List<Settlement> released = orderSettlements.stream()
                .filter(s -> s.getStatus() == SettlementStatus.AVAILABLE || s.getStatus() == SettlementStatus.COMPLETED)
                .sorted(java.util.Comparator.comparing(Settlement::getMerchantId)).toList();
        Map<Long, Wallet> merchantWallets = new java.util.LinkedHashMap<>();
        for (Settlement settlement : released) {
            Wallet merchant = getOrCreateMerchantWalletEntity(settlement.getMerchantId());
            if (merchant.getBalance().compareTo(settlement.getMerchantAmount()) < 0
                    || value(merchant.getAvailableBalance()).compareTo(settlement.getMerchantAmount()) < 0) {
                throw new BadRequestException("Merchant earnings are unavailable for this return. Retry after funding the merchant wallet.");
            }
            merchantWallets.put(settlement.getMerchantId(), merchant);
        }
        BigDecimal commissions = released.stream().map(Settlement::getPlatformCommission)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal fee = transactionRepository.findByTransactionReference("SETTLE-" + orderId + "-DELIVERY-FEE")
                .filter(tx -> tx.getStatus() == TransactionStatus.SUCCESS).map(WalletTransaction::getAmount).orElse(BigDecimal.ZERO);
        BigDecimal platformEarnings = commissions.add(fee);
        if (value(custodian.getAvailableBalance()).compareTo(platformEarnings) < 0) {
            throw new BadRequestException("Platform earnings are unavailable for this return");
        }
        // All monetary checks precede mutations; the enclosing wallet transaction also credits the customer.
        cancelSettlementsForOrder(orderId, "Order refunded");
        for (Settlement settlement : released) {
            Wallet merchant = merchantWallets.get(settlement.getMerchantId());
            merchant.setBalance(merchant.getBalance().subtract(settlement.getMerchantAmount()));
            merchant.setAvailableBalance(merchant.getAvailableBalance().subtract(settlement.getMerchantAmount()));
            walletRepository.save(merchant);
            custodian.setBalance(custodian.getBalance().add(settlement.getMerchantAmount()));
            settlement.setStatus(SettlementStatus.REFUNDED);
            settlementRepository.save(settlement);
            transactionRepository.save(WalletTransaction.builder()
                    .transactionReference("SETTLE-" + orderId + "-M" + settlement.getMerchantId() + "-REFUNDED")
                    .wallet(merchant).userId(merchant.getUserId()).transactionType(TransactionType.DEBIT)
                    .amount(settlement.getMerchantAmount()).balanceAfter(merchant.getBalance()).status(TransactionStatus.SUCCESS)
                    .description("Returned order earnings reversed for order #" + orderId)
                    .sourceParty("MERCHANT_WALLET_" + merchant.getUserId()).destinationParty("PLATFORM_ESCROW").build());
            transactionRepository.save(WalletTransaction.builder()
                    .transactionReference("ESCROW-" + orderId + "-M" + settlement.getMerchantId() + "-RETURN-CREDIT")
                    .wallet(custodian).userId(custodian.getUserId()).transactionType(TransactionType.CREDIT)
                    .amount(settlement.getMerchantAmount()).balanceAfter(custodian.getBalance()).status(TransactionStatus.SUCCESS)
                    .description("Returned merchant earnings reclaimed for order #" + orderId)
                    .sourceParty("MERCHANT_WALLET_" + merchant.getUserId()).destinationParty("PLATFORM_ESCROW").build());
        }
        custodian.setAvailableBalance(value(custodian.getAvailableBalance()).subtract(platformEarnings));
        if (platformEarnings.signum() > 0) {
            transactionRepository.save(WalletTransaction.builder()
                    .transactionReference("COMM-" + orderId + "-RETURN-REVERSAL")
                    .wallet(custodian).userId(custodian.getUserId()).transactionType(TransactionType.DEBIT)
                    .amount(platformEarnings).balanceAfter(custodian.getAvailableBalance()).status(TransactionStatus.SUCCESS)
                    .description("Returned order commission and delivery fee reversed for order #" + orderId)
                    .sourceParty("PLATFORM_ADMIN_TREASURY").destinationParty("PLATFORM_ESCROW").build());
        }
        walletRepository.save(custodian);
    }

    private BigDecimal value(BigDecimal amount) { return amount != null ? amount : BigDecimal.ZERO; }

    @Override
    @Transactional
    public MerchantWalletDto getMerchantWallet(Long merchantId) {
        Wallet wallet = getOrCreateMerchantWalletEntity(merchantId);
        BigDecimal totalEarnings = settlementRepository.sumTotalEarningsByMerchantId(merchantId);
        BigDecimal pending = wallet.getPendingBalance() != null ? wallet.getPendingBalance() : BigDecimal.ZERO;
        BigDecimal available = wallet.getAvailableBalance() != null ? wallet.getAvailableBalance() : (wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO);

        return MerchantWalletDto.builder()
                .id(wallet.getId())
                .merchantId(merchantId)
                .pendingBalance(pending)
                .availableBalance(available)
                .totalBalance(available.add(pending))
                .totalEarnings(totalEarnings != null ? totalEarnings : BigDecimal.ZERO)
                .currency(wallet.getCurrency() != null ? wallet.getCurrency() : "INR")
                .status(wallet.getStatus())
                .createdAt(wallet.getCreatedAt())
                .updatedAt(wallet.getUpdatedAt())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<SettlementDto> getMerchantSettlements(Long merchantId, SettlementStatus status, Pageable pageable) {
        if (status != null) {
            return settlementRepository.findByMerchantIdAndStatusOrderByCreatedAtDesc(merchantId, status, pageable)
                    .map(this::mapToDto);
        }
        return settlementRepository.findByMerchantIdOrderByCreatedAtDesc(merchantId, pageable)
                .map(this::mapToDto);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<WalletTransactionDto> getMerchantTransactions(Long merchantId, Pageable pageable) {
        return transactionRepository.findByUserIdOrderByCreatedAtDesc(merchantId, pageable)
                .map(tx -> WalletTransactionDto.builder()
                        .id(tx.getId())
                        .transactionReference(tx.getTransactionReference())
                        .walletId(tx.getWallet() != null ? tx.getWallet().getId() : null)
                        .userId(tx.getUserId())
                        .transactionType(tx.getTransactionType())
                        .amount(tx.getAmount())
                        .balanceAfter(tx.getBalanceAfter())
                        .status(tx.getStatus())
                        .description(tx.getDescription())
                        .sourceParty(tx.getSourceParty())
                        .destinationParty(tx.getDestinationParty())
                        .createdAt(tx.getCreatedAt())
                        .build());
    }

    @Override
    @Transactional(readOnly = true)
    public Page<SettlementDto> getAdminSettlements(SettlementStatus status, Long merchantId, Long orderId, Pageable pageable) {
        if (merchantId != null) {
            return getMerchantSettlements(merchantId, status, pageable);
        }
        if (status != null) {
            return settlementRepository.findByStatusOrderByCreatedAtDesc(status, pageable).map(this::mapToDto);
        }
        return settlementRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::mapToDto);
    }

    @Override
    @Transactional
    public PlatformCommissionSummaryDto getAdminCommissionSummary() {
        BigDecimal gmv = settlementRepository.sumTotalGrossMerchandiseValue();
        BigDecimal totalCommission = settlementRepository.sumTotalPlatformCommission();
        BigDecimal pendingCommission = settlementRepository.sumPendingPlatformCommission();
        BigDecimal settledCommission = settlementRepository.sumSettledPlatformCommission();

        long pendingCount = settlementRepository.countByStatus(SettlementStatus.PENDING);
        long completedCount = settlementRepository.countByStatus(SettlementStatus.AVAILABLE) + settlementRepository.countByStatus(SettlementStatus.COMPLETED);
        long cancelledCount = settlementRepository.countByStatus(SettlementStatus.CANCELLED);
        long totalCount = settlementRepository.count();

        return PlatformCommissionSummaryDto.builder()
                .configuredCommissionPercentage(getConfiguredCommissionPercentage())
                .totalGrossMerchandiseValue(gmv != null ? gmv : BigDecimal.ZERO)
                .totalPlatformCommission(totalCommission != null ? totalCommission : BigDecimal.ZERO)
                .pendingPlatformCommission(pendingCommission != null ? pendingCommission : BigDecimal.ZERO)
                .settledPlatformCommission(settledCommission != null ? settledCommission : BigDecimal.ZERO)
                .totalSettlementsCount(totalCount)
                .pendingSettlementsCount(pendingCount)
                .completedSettlementsCount(completedCount)
                .cancelledSettlementsCount(cancelledCount)
                .build();
    }

    @Override
    @Transactional
    public int syncPreviousOrdersCommission() {
        log.info("Starting synchronization of settlements and platform commissions for orders...");

        BigDecimal settledCommission = settlementRepository.sumSettledPlatformCommission();
        BigDecimal pendingCommission = settlementRepository.sumPendingPlatformCommission();

        Wallet adminWallet = getOrCreateAdminWalletEntity();
        BigDecimal calculatedAdminBalance = adminWallet.getBalance();

        adminWallet.setPendingBalance(pendingCommission != null ? pendingCommission : BigDecimal.ZERO);
        walletRepository.save(adminWallet);

        log.info("Admin Treasury synchronized: Balance = ₹{}, Pending = ₹{}", calculatedAdminBalance, pendingCommission);
        return (int) settlementRepository.count();
    }

    @Override
    public BigDecimal getConfiguredCommissionPercentage() {
        return defaultCommissionPercentage != null ? defaultCommissionPercentage : new BigDecimal("10.00");
    }

    private Wallet getOrCreateAdminWalletEntity() {
        List<Wallet> admins = walletRepository.findAdminWallets();
        if (!admins.isEmpty()) {
            return admins.get(0);
        }
        return walletRepository.findByUserId(0L)
                .orElseGet(() -> {
                    Wallet adminWallet = Wallet.builder()
                            .userId(0L)
                            .role(UserRole.ADMIN)
                            .balance(new BigDecimal("1000000.00"))
                            .pendingBalance(BigDecimal.ZERO)
                            .availableBalance(new BigDecimal("1000000.00"))
                            .currency("INR")
                            .status(WalletStatus.ACTIVE)
                            .build();
                    return walletRepository.save(adminWallet);
                });
    }

    private Wallet getOrCreateMerchantWalletEntity(Long merchantId) {
        return walletRepository.findByUserId(merchantId)
                .orElseGet(() -> {
                    Wallet wallet = Wallet.builder()
                            .userId(merchantId)
                            .role(UserRole.MERCHANT)
                            .balance(BigDecimal.ZERO)
                            .pendingBalance(BigDecimal.ZERO)
                            .availableBalance(BigDecimal.ZERO)
                            .currency("INR")
                            .status(WalletStatus.ACTIVE)
                            .build();
                    return walletRepository.save(wallet);
                });
    }

    private SettlementDto mapToDto(Settlement settlement) {
        return SettlementDto.builder()
                .id(settlement.getId())
                .orderId(settlement.getOrderId())
                .orderNumber(settlement.getOrderNumber())
                .merchantId(settlement.getMerchantId())
                .grossAmount(settlement.getGrossAmount())
                .commissionPercentage(settlement.getCommissionPercentage())
                .platformCommission(settlement.getPlatformCommission())
                .merchantAmount(settlement.getMerchantAmount())
                .status(settlement.getStatus())
                .createdAt(settlement.getCreatedAt())
                .updatedAt(settlement.getUpdatedAt())
                .build();
    }
}
