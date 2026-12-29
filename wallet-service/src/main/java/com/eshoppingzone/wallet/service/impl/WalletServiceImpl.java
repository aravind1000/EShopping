package com.eshoppingzone.wallet.service.impl;

import com.eshoppingzone.wallet.dto.*;
import com.eshoppingzone.wallet.enums.TransactionStatus;
import com.eshoppingzone.wallet.enums.TransactionType;
import com.eshoppingzone.wallet.enums.UserRole;
import com.eshoppingzone.wallet.enums.WalletStatus;
import com.eshoppingzone.wallet.exception.ConflictException;
import com.eshoppingzone.wallet.exception.InsufficientBalanceException;
import com.eshoppingzone.wallet.exception.ResourceNotFoundException;
import com.eshoppingzone.wallet.entity.Wallet;
import com.eshoppingzone.wallet.entity.WalletTransaction;
import com.eshoppingzone.wallet.repository.WalletRepository;
import com.eshoppingzone.wallet.repository.WalletTransactionRepository;
import com.eshoppingzone.wallet.service.WalletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
@Transactional
public class WalletServiceImpl implements WalletService {

    private static final Logger log = LoggerFactory.getLogger(WalletServiceImpl.class);

    private final com.eshoppingzone.wallet.service.SettlementService settlements;
    private final WalletRepository walletRepository;
    private final WalletTransactionRepository transactionRepository;
    private final org.springframework.context.ApplicationEventPublisher events;

    public WalletServiceImpl(WalletRepository walletRepository,
                             WalletTransactionRepository transactionRepository, org.springframework.context.ApplicationEventPublisher events, com.eshoppingzone.wallet.service.SettlementService settlements) {
        this.settlements = settlements;
        this.events = events;
        this.walletRepository = walletRepository;
        this.transactionRepository = transactionRepository;
    }

    @Override
    @Transactional
    public WalletDto getWallet(Long userId) {
        UserRole currentRole = null;
        try {
            currentRole = com.eshoppingzone.wallet.security.SecurityUtils.getCurrentUserRole();
        } catch (Exception ignored) {}

        Wallet wallet;
        if (currentRole == UserRole.ADMIN) {
            wallet = getOrCreateAdminWallet();
        } else {
            wallet = getOrCreateWallet(userId, UserRole.CUSTOMER);
        }
        return mapToDto(wallet);
    }

    @Override
    @Transactional
    public BigDecimal getBalance(Long userId) {
        UserRole currentRole = null;
        try {
            currentRole = com.eshoppingzone.wallet.security.SecurityUtils.getCurrentUserRole();
        } catch (Exception ignored) {}

        if (currentRole == UserRole.ADMIN) {
            return getOrCreateAdminWallet().getBalance();
        }
        Wallet wallet = getOrCreateWallet(userId, UserRole.CUSTOMER);
        return wallet.getBalance();
    }

    @Override
    @Transactional
    public WalletDto getAdminWallet() {
        return mapToDto(getOrCreateAdminWallet());
    }

    @Override
    public WalletDto topUp(Long userId, WalletTopUpRequest request) {
        String topUpRef = "TOPUP-" + request.getReferenceId();
        if (transactionRepository.findByTransactionReference(topUpRef).isPresent()) {
            throw new ConflictException("Top-up reference already processed: " + request.getReferenceId());
        }

        Wallet wallet = getOrCreateWallet(userId, UserRole.CUSTOMER);
        BigDecimal newBal = wallet.getBalance().add(request.getAmount());
        wallet.setBalance(newBal);
        wallet.setAvailableBalance(newBal);
        Wallet saved = walletRepository.save(wallet);

        WalletTransaction tx = WalletTransaction.builder()
                .transactionReference(topUpRef)
                .wallet(saved)
                .userId(userId)
                .transactionType(TransactionType.CREDIT)
                .amount(request.getAmount())
                .balanceAfter(saved.getBalance())
                .status(TransactionStatus.SUCCESS)
                .description("Wallet Top-up")
                .sourceParty("EXTERNAL_PAYMENT_GATEWAY")
                .destinationParty("USER_WALLET")
                .build();
        transactionRepository.save(tx);

        events.publishEvent(new com.eshoppingzone.wallet.event.WalletTopUpRecorded(userId, request.getAmount(), topUpRef));
        log.info("Top-up successful for userId: {}, amount: {}, new balance: {}", userId, request.getAmount(), saved.getBalance());
        return mapToDto(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<WalletTransactionDto> getTransactions(Long userId, Pageable pageable) {
        return transactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(this::mapToTxDto);
    }

    @Override
    @Transactional(readOnly = true)
    public WalletTransactionDto getTransactionByReference(String transactionReference) {
        WalletTransaction tx = transactionRepository.findByTransactionReference(transactionReference)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found with reference: " + transactionReference));
        return mapToTxDto(tx);
    }

    @Override
    public InternalWalletTransferResponse transferCustomerToAdmin(InternalWalletTransferRequest request) {
        validateOrderTransfer(request, "ORDER-");
        Wallet adminWallet = getOrCreateAdminWallet();
        String customerTxRef = request.getTransactionReference() + "-CUST-DEBIT";
        String adminTxRef = request.getTransactionReference() + "-ADMIN-CREDIT";

        // Idempotency check
        Optional<WalletTransaction> existingTx = transactionRepository.findByTransactionReference(customerTxRef);
        if (existingTx.isPresent()) {
            requireMatchingTransaction(existingTx.get(), request, "CUSTOMER_WALLET_" + request.getCustomerUserId(), "PLATFORM_ESCROW");
            log.info("Duplicate customer-to-admin transfer detected for reference: {}. Returning existing record.", request.getTransactionReference());
            Wallet customerWallet = walletRepository.findByUserId(request.getCustomerUserId()).orElseThrow();
            return InternalWalletTransferResponse.builder()
                    .successful(true)
                    .transactionReference(request.getTransactionReference())
                    .amount(request.getAmount())
                    .status(TransactionStatus.SUCCESS)
                    .message("Transaction already processed successfully")
                    .customerRemainingBalance(customerWallet.getBalance())
                    .processedAt(existingTx.get().getCreatedAt())
                    .build();
        }

        Wallet customerWallet = walletRepository.findByUserId(request.getCustomerUserId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer wallet not found for userId: " + request.getCustomerUserId()));

        if (customerWallet.getRole() != UserRole.CUSTOMER) {
            throw new ConflictException("Order payments require a customer wallet");
        }

        if (customerWallet.getStatus() != WalletStatus.ACTIVE) {
            throw new InsufficientBalanceException("Customer wallet is not active");
        }

        if (customerWallet.getBalance().compareTo(request.getAmount()) < 0) {
            log.warn("Insufficient funds for customerId: {}. Balance: {}, Required: {}",
                    request.getCustomerUserId(), customerWallet.getBalance(), request.getAmount());
            throw new InsufficientBalanceException("Insufficient balance in customer wallet. Available: " + customerWallet.getBalance());
        }

        // Hold the full payment in custody until delivery; settlement releases earnings once.
        customerWallet.setBalance(customerWallet.getBalance().subtract(request.getAmount()));
        customerWallet.setAvailableBalance(customerWallet.getBalance());

        if (adminWallet.getAvailableBalance() == null) {
            adminWallet.setAvailableBalance(adminWallet.getBalance());
        }
        adminWallet.setBalance(adminWallet.getBalance().add(request.getAmount()));

        Wallet savedCustomerWallet = walletRepository.save(customerWallet);
        Wallet savedAdminWallet = walletRepository.save(adminWallet);

        // Record customer debit transaction (100%)
        WalletTransaction custTx = WalletTransaction.builder()
                .transactionReference(customerTxRef)
                .wallet(savedCustomerWallet)
                .userId(request.getCustomerUserId())
                .transactionType(TransactionType.DEBIT)
                .amount(request.getAmount())
                .balanceAfter(savedCustomerWallet.getBalance())
                .status(TransactionStatus.SUCCESS)
                .description("Order Payment for order: " + request.getOrderId())
                .sourceParty("CUSTOMER_WALLET_" + request.getCustomerUserId())
                .destinationParty("PLATFORM_ESCROW")
                .build();
        transactionRepository.save(custTx);

        // Record the funded order escrow using the existing payment reference.
        WalletTransaction adminTx = WalletTransaction.builder()
                .transactionReference(adminTxRef)
                .wallet(savedAdminWallet)
                .userId(adminWallet.getUserId())
                .transactionType(TransactionType.CREDIT)
                .amount(request.getAmount())
                .balanceAfter(savedAdminWallet.getBalance())
                .status(TransactionStatus.SUCCESS)
                .description("Order escrow funding for order: " + request.getOrderId())
                .sourceParty("CUSTOMER_WALLET_" + request.getCustomerUserId())
                .destinationParty("PLATFORM_ESCROW")
                .build();
        transactionRepository.save(adminTx);

        log.info("Order escrow funded: Customer {} debited {}, custodian credited {}",
                request.getCustomerUserId(), request.getAmount(), request.getAmount());

        return InternalWalletTransferResponse.builder()
                .successful(true)
                .transactionReference(request.getTransactionReference())
                .amount(request.getAmount())
                .status(TransactionStatus.SUCCESS)
                .message("Order payment held in escrow until delivery")
                .customerRemainingBalance(savedCustomerWallet.getBalance())
                .processedAt(Instant.now())
                .build();
    }

    @Override
    public InternalWalletTransferResponse transferAdminToCustomer(InternalWalletTransferRequest request) {
        validateOrderTransfer(request, "REFUND-");
        Wallet adminWallet = getOrCreateAdminWallet();
        String adminRefundTxRef = request.getTransactionReference() + "-ADMIN-DEBIT";
        String customerRefundTxRef = request.getTransactionReference() + "-CUST-CREDIT";

        // Idempotency check
        Optional<WalletTransaction> existingTx = transactionRepository.findByTransactionReference(adminRefundTxRef);
        if (existingTx.isPresent()) {
            requireMatchingTransaction(existingTx.get(), request, "ADMIN_WALLET", "CUSTOMER_WALLET_" + request.getCustomerUserId());
            log.info("Duplicate refund transfer detected for reference: {}. Returning existing record.", request.getTransactionReference());
            Wallet customerWallet = walletRepository.findByUserId(request.getCustomerUserId()).orElseThrow();
            return InternalWalletTransferResponse.builder()
                    .successful(true)
                    .transactionReference(request.getTransactionReference())
                    .amount(request.getAmount())
                    .status(TransactionStatus.SUCCESS)
                    .message("Refund already processed successfully")
                    .customerRemainingBalance(customerWallet.getBalance())
                    .processedAt(existingTx.get().getCreatedAt())
                    .build();
        }

        settlements.reverseSettlementsForRefund(request.getOrderId(), request.getAmount());
        if (adminWallet.getBalance().compareTo(request.getAmount()) < 0) {
            throw new InsufficientBalanceException("Admin settlement wallet has insufficient funds for refund");
        }

        Wallet customerWallet = getOrCreateWallet(request.getCustomerUserId(), UserRole.CUSTOMER);

        // Atomic financial mutation: Admin DEBIT + Customer CREDIT
        adminWallet.setBalance(adminWallet.getBalance().subtract(request.getAmount()));
        customerWallet.setBalance(customerWallet.getBalance().add(request.getAmount()));
        customerWallet.setAvailableBalance(customerWallet.getBalance());
        BigDecimal adminAvailable = adminWallet.getAvailableBalance() != null
                ? adminWallet.getAvailableBalance() : adminWallet.getBalance();
        adminWallet.setAvailableBalance(adminAvailable.min(adminWallet.getBalance()));

        Wallet savedAdminWallet = walletRepository.save(adminWallet);
        Wallet savedCustomerWallet = walletRepository.save(customerWallet);

        // Record admin debit transaction
        WalletTransaction adminTx = WalletTransaction.builder()
                .transactionReference(adminRefundTxRef)
                .wallet(savedAdminWallet)
                .userId(adminWallet.getUserId())
                .transactionType(TransactionType.DEBIT)
                .amount(request.getAmount())
                .balanceAfter(savedAdminWallet.getBalance())
                .status(TransactionStatus.SUCCESS)
                .description("Refund for order: " + request.getOrderId())
                .sourceParty("ADMIN_WALLET")
                .destinationParty("CUSTOMER_WALLET_" + request.getCustomerUserId())
                .build();
        transactionRepository.save(adminTx);

        // Record customer credit transaction
        WalletTransaction custTx = WalletTransaction.builder()
                .transactionReference(customerRefundTxRef)
                .wallet(savedCustomerWallet)
                .userId(request.getCustomerUserId())
                .transactionType(TransactionType.REFUND)
                .amount(request.getAmount())
                .balanceAfter(savedCustomerWallet.getBalance())
                .status(TransactionStatus.SUCCESS)
                .description("Refund received for order: " + request.getOrderId())
                .sourceParty("ADMIN_WALLET")
                .destinationParty("CUSTOMER_WALLET_" + request.getCustomerUserId())
                .build();
        transactionRepository.save(custTx);

        log.info("Atomic refund SUCCESS: Admin debited {}, new balance {}; Customer {} credited {}, new balance {}",
                request.getAmount(), savedAdminWallet.getBalance(), request.getCustomerUserId(), request.getAmount(), savedCustomerWallet.getBalance());

        return InternalWalletTransferResponse.builder()
                .successful(true)
                .transactionReference(request.getTransactionReference())
                .amount(request.getAmount())
                .status(TransactionStatus.SUCCESS)
                .message("Refund transfer completed successfully")
                .customerRemainingBalance(savedCustomerWallet.getBalance())
                .processedAt(Instant.now())
                .build();
    }

    private void validateOrderTransfer(InternalWalletTransferRequest request, String prefix) {
        if (request == null || request.getOrderId() == null || request.getOrderId() <= 0
                || request.getCustomerUserId() == null || request.getCustomerUserId() <= 0
                || request.getAmount() == null || request.getAmount().signum() <= 0
                || request.getAmount().stripTrailingZeros().scale() > 2
                || !(prefix + request.getOrderId()).equals(request.getTransactionReference())) {
            throw new com.eshoppingzone.wallet.exception.BadRequestException("Transfer must match the full order reference and a positive currency amount");
        }
    }

    private void requireMatchingTransaction(WalletTransaction transaction, InternalWalletTransferRequest request, String source, String destination) {
        if (transaction.getStatus() != TransactionStatus.SUCCESS || transaction.getAmount() == null
                || transaction.getAmount().compareTo(request.getAmount()) != 0
                || !source.equals(transaction.getSourceParty()) || !destination.equals(transaction.getDestinationParty())) {
            throw new ConflictException("Transfer reference is already bound to a different transaction");
        }
    }

    private Wallet getOrCreateWallet(Long userId, UserRole role) {
        return walletRepository.findByUserId(userId)
                .map(wallet -> {
                    if (wallet.getRole() != role) throw new ConflictException("Wallet account role does not match the requested transfer");
                    return wallet;
                })
                .orElseGet(() -> {
                    Wallet newWallet = Wallet.builder()
                            .userId(userId)
                            .role(role)
                            .balance(BigDecimal.ZERO)
                            .pendingBalance(BigDecimal.ZERO)
                            .availableBalance(BigDecimal.ZERO)
                            .currency("INR")
                            .status(WalletStatus.ACTIVE)
                            .build();
                    return walletRepository.save(newWallet);
                });
    }

    private Wallet getOrCreateAdminWallet() {
        List<Wallet> admins = walletRepository.findAdminWallets();
        if (!admins.isEmpty()) {
            return admins.get(0);
        }

        // Provision reserved platform system admin escrow wallet (userId: 0L)
        return walletRepository.findByUserId(0L)
                .orElseGet(() -> {
                    Wallet adminWallet = Wallet.builder()
                            .userId(0L)
                            .role(UserRole.ADMIN)
                            .balance(new BigDecimal("1000000.00")) // Initial balance for admin settlement
                            .pendingBalance(BigDecimal.ZERO)
                            .availableBalance(new BigDecimal("1000000.00"))
                            .currency("INR")
                            .status(WalletStatus.ACTIVE)
                            .build();
                    return walletRepository.save(adminWallet);
                });
    }

    private Wallet getOrCreateMerchantWallet(Long merchantId) {
        if (merchantId != null) {
            return walletRepository.findByUserId(merchantId)
                    .orElseGet(() -> {
                        Wallet w = Wallet.builder()
                                .userId(merchantId)
                                .role(UserRole.MERCHANT)
                                .balance(BigDecimal.ZERO)
                                .pendingBalance(BigDecimal.ZERO)
                                .availableBalance(BigDecimal.ZERO)
                                .currency("INR")
                                .status(WalletStatus.ACTIVE)
                                .build();
                        return walletRepository.save(w);
                    });
        }

        List<Wallet> merchants = walletRepository.findByRole(UserRole.MERCHANT);
        if (!merchants.isEmpty()) {
            return merchants.get(0);
        }

        // Fallback default merchant ID 2 (merchant_bob)
        return walletRepository.findByUserId(2L)
                .orElseGet(() -> {
                    Wallet w = Wallet.builder()
                            .userId(2L)
                            .role(UserRole.MERCHANT)
                            .balance(BigDecimal.ZERO)
                            .pendingBalance(BigDecimal.ZERO)
                            .availableBalance(BigDecimal.ZERO)
                            .currency("INR")
                            .status(WalletStatus.ACTIVE)
                            .build();
                    return walletRepository.save(w);
                });
    }


    private WalletDto mapToDto(Wallet wallet) {
        BigDecimal pending = wallet.getPendingBalance() != null ? wallet.getPendingBalance() : BigDecimal.ZERO;
        BigDecimal available = wallet.getAvailableBalance() != null ? wallet.getAvailableBalance() : (wallet.getBalance() != null ? wallet.getBalance() : BigDecimal.ZERO);
        BigDecimal primaryBal = wallet.getBalance() != null ? wallet.getBalance() : available;

        return WalletDto.builder()
                .id(wallet.getId())
                .userId(wallet.getUserId())
                .role(wallet.getRole())
                .balance(primaryBal)
                .pendingBalance(pending)
                .availableBalance(available)
                .totalEarnings(available)
                .currency(wallet.getCurrency())
                .status(wallet.getStatus())
                .version(wallet.getVersion())
                .createdAt(wallet.getCreatedAt())
                .updatedAt(wallet.getUpdatedAt())
                .build();
    }

    private WalletTransactionDto mapToTxDto(WalletTransaction tx) {
        return WalletTransactionDto.builder()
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
                .build();
    }
}
