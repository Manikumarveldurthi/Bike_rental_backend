package com.business.bikerental.payment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** HMAC-SHA256 verification exactly as Razorpay documents it. Constant-time comparison. Pure, no I/O. */
public final class RazorpaySignature {
    private RazorpaySignature() {}

    /** Checkout callback: HMAC(order_id + "|" + payment_id) with the API key secret. */
    public static boolean verifyPayment(String orderId, String paymentId, String signature, String keySecret) {
        return orderId != null && paymentId != null && matches(orderId + "|" + paymentId, signature, keySecret);
    }

    /** Webhook: HMAC(raw request body) with the webhook secret. Body must be the unparsed bytes as received. */
    public static boolean verifyWebhook(String rawBody, String signature, String webhookSecret) {
        return rawBody != null && matches(rawBody, signature, webhookSecret);
    }

    private static boolean matches(String payload, String signature, String secret) {
        if (signature == null || secret == null || secret.isBlank()) return false;   // missing secret must never "verify"
        return MessageDigest.isEqual(hmacHex(payload, secret).getBytes(StandardCharsets.UTF_8),
                signature.trim().getBytes(StandardCharsets.UTF_8));
    }

    static String hmacHex(String payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] out = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HMAC failure", e);
        }
    }
}
