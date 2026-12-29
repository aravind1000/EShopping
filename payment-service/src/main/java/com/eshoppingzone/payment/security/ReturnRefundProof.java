package com.eshoppingzone.payment.security;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/** A short-lived authorization for the approved order return, separate from user access tokens. */
public final class ReturnRefundProof {
    public static final String HEADER = "X-Return-Refund-Proof";
    private ReturnRefundProof() {}
    public static String issue(String secret, Long paymentId, Long orderId, Long customerId, Long returnId, BigDecimal amount, Instant now) {
        long issued = now.getEpochSecond();
        return issued + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(secret, paymentId, orderId, customerId, returnId, amount, issued));
    }
    public static boolean valid(String secret, String proof, Long paymentId, Long orderId, Long customerId, Long returnId, BigDecimal amount, Instant now) {
        if (proof == null || proof.length() > 150) return false;
        try {
            String[] parts = proof.split("\\.", -1);
            if (parts.length != 2) return false;
            long issued = Long.parseLong(parts[0]);
            long age = now.getEpochSecond() - issued;
            if (age < -10 || age > 90) return false;
            return MessageDigest.isEqual(sign(secret, paymentId, orderId, customerId, returnId, amount, issued), Base64.getUrlDecoder().decode(parts[1]));
        } catch (RuntimeException ex) { return false; }
    }
    private static byte[] sign(String secret, Long paymentId, Long orderId, Long customerId, Long returnId, BigDecimal amount, long issued) {
        if (secret == null || secret.length() < 32 || paymentId == null || orderId == null || customerId == null || returnId == null || returnId <= 0 || amount == null || amount.signum() <= 0)
            throw new IllegalArgumentException("Invalid return refund authorization context");
        String content = "return-refund:v1|" + paymentId + "|" + orderId + "|" + customerId + "|" + returnId + "|" + amount.stripTrailingZeros().toPlainString() + "|" + issued;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(content.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException("Return refund authorization unavailable", ex); }
    }
}
