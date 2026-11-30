package com.business.bikerental.payment;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class RazorpaySignatureTest {
    // Vectors generated independently with Python hmac/hashlib.
    private static final String SIG = "18bfc0baafae8f6367711ee362f2201aaa3654274683100e5367bb9a2bd29cbe";
    private static final String WH = "4673dd707ef4c41b987cb7fefe1583142dc702388c93145b7814b9ad3d3c183e";

    @Test
    void validPaymentSignatureVerifies() {
        assertTrue(RazorpaySignature.verifyPayment("order_123", "pay_456", SIG, "secret"));
    }

    @Test
    void tamperedFieldsOrSecretFail() {
        assertFalse(RazorpaySignature.verifyPayment("order_123", "pay_457", SIG, "secret"));
        assertFalse(RazorpaySignature.verifyPayment("order_124", "pay_456", SIG, "secret"));
        assertFalse(RazorpaySignature.verifyPayment("order_123", "pay_456", SIG, "other"));
        assertFalse(RazorpaySignature.verifyPayment("order_123", "pay_456", null, "secret"));
    }

    @Test
    void blankOrMissingSecretNeverVerifies() {
        String sig = RazorpaySignature.hmacHex("order_123|pay_456", "secret");
        assertFalse(RazorpaySignature.verifyPayment("order_123", "pay_456", sig, ""));
        assertFalse(RazorpaySignature.verifyPayment("order_123", "pay_456", sig, null));
        assertFalse(RazorpaySignature.verifyWebhook("{}", RazorpaySignature.hmacHex("{}", "whsec"), ""));
    }

    @Test
    void webhookVerifiesOverExactRawBody() {
        String body = "{\"event\":\"payment.captured\"}";
        assertTrue(RazorpaySignature.verifyWebhook(body, WH, "whsec"));
        assertFalse(RazorpaySignature.verifyWebhook(body + " ", WH, "whsec"));   // any byte change breaks it
    }
}
