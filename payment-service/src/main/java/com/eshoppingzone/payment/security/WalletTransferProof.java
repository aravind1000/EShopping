package com.eshoppingzone.payment.security;

import com.eshoppingzone.payment.dto.InternalWalletTransferRequest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/** Authenticates a specific payment-service wallet mutation, independently of user credentials. */
public final class WalletTransferProof {
    private WalletTransferProof() {}

    public static String issue(String secret, String direction, InternalWalletTransferRequest request, Instant now) {
        long issued = now.getEpochSecond();
        return issued + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(secret, direction, request, issued));
    }

    public static boolean valid(String secret, String direction, InternalWalletTransferRequest request, Instant now) {
        String proof = request.getAuthorizationProof();
        if (proof == null || proof.length() > 150) return false;
        try {
            String[] parts = proof.split("\\.", -1);
            if (parts.length != 2) return false;
            long issued = Long.parseLong(parts[0]);
            long age = now.getEpochSecond() - issued;
            if (age < -10 || age > 90) return false;
            return MessageDigest.isEqual(sign(secret, direction, request, issued), Base64.getUrlDecoder().decode(parts[1]));
        } catch (RuntimeException ex) { return false; }
    }

    private static byte[] sign(String secret, String direction, InternalWalletTransferRequest request, long issued) {
        if (secret == null || secret.length() < 32 || request.getCustomerUserId() == null
                || request.getOrderId() == null || request.getAmount() == null || request.getAmount().signum() <= 0
                || request.getTransactionReference() == null) throw new IllegalArgumentException("Invalid wallet transfer authorization context");
        String content = "wallet-transfer:v1|" + direction + "|" + request.getOrderId() + "|" + request.getCustomerUserId()
                + "|" + request.getAmount().stripTrailingZeros().toPlainString() + "|" + request.getTransactionReference() + "|" + issued;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException("Wallet transfer authorization unavailable", ex); }
    }
}
