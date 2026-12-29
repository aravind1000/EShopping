package com.eshoppingzone.wallet.controller;

import com.eshoppingzone.wallet.dto.InternalWalletTransferRequest;
import com.eshoppingzone.wallet.dto.WalletTransactionDto;
import com.eshoppingzone.wallet.enums.UserRole;
import com.eshoppingzone.wallet.exception.ForbiddenException;
import com.eshoppingzone.wallet.security.UserPrincipal;
import com.eshoppingzone.wallet.security.WalletTransferProof;
import com.eshoppingzone.wallet.service.WalletService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WalletTransferSecurityTest {
    private static final String SECRET = "isolated-wallet-transfer-proof-test-secret-32-characters";
    private final WalletService service = mock(WalletService.class);
    private final WalletController controller = new WalletController(service);

    @BeforeEach void configureSecret() { ReflectionTestUtils.setField(controller, "walletTransferSecret", SECRET); }
    @AfterEach void clearAuthentication() { SecurityContextHolder.clearContext(); }

    @Test void unsignedInternalMutationIsRejectedBeforeAnyWalletAction() {
        assertThrows(ForbiddenException.class, () -> controller.transferCustomerToAdmin(request()));
        assertThrows(ForbiddenException.class, () -> controller.transferAdminToCustomer(request()));
        verifyNoInteractions(service);
    }

    @Test void signedPaymentCanTransferAndAuthorizationCannotSwitchDirectionOrCustomer() {
        InternalWalletTransferRequest request = request();
        request.setAuthorizationProof(WalletTransferProof.issue(SECRET, "customer-to-admin", request, Instant.now()));
        assertDoesNotThrow(() -> controller.transferCustomerToAdmin(request));
        verify(service).transferCustomerToAdmin(request);
        assertThrows(ForbiddenException.class, () -> controller.transferAdminToCustomer(request));
        request.setCustomerUserId(8L);
        assertThrows(ForbiddenException.class, () -> controller.transferCustomerToAdmin(request));
        verifyNoMoreInteractions(service);
    }

    @Test void expiredAuthorizationCannotTransferFunds() {
        InternalWalletTransferRequest request = request();
        request.setAuthorizationProof(WalletTransferProof.issue(SECRET, "customer-to-admin", request, Instant.now().minusSeconds(100)));
        assertThrows(ForbiddenException.class, () -> controller.transferCustomerToAdmin(request));
        verifyNoInteractions(service);
    }

    @Test void transactionReferenceLookupCannotExposeAnotherCustomersLedger() {
        var principal = UserPrincipal.builder().userId(8L).role(UserRole.CUSTOMER).build();
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
        when(service.getTransactionByReference("REFUND-20-CUST-CREDIT")).thenReturn(WalletTransactionDto.builder().userId(7L).build());
        assertThrows(ForbiddenException.class, () -> controller.getTransactionByReference("REFUND-20-CUST-CREDIT"));
    }

    private InternalWalletTransferRequest request() {
        return InternalWalletTransferRequest.builder().orderId(20L).customerUserId(7L)
                .amount(new BigDecimal("100.00")).transactionReference("ORDER-20").build();
    }
}
