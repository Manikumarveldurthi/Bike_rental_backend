package com.business.bikerental.payment;

/** Port to the gateway so services are testable without network access. */
public interface RazorpayClient {
    /** @return the Razorpay order id. Amount is in paise and always computed server-side. */
    String createOrder(long amountPaise, String currency, String receipt);

    /**
     * Refund (part of) a captured payment. {@code receipt} is our own unique reference for this refund and is what
     * {@link #findRefundIdByReceipt} searches by, so a retry after a timeout can never refund twice.
     * @return the Razorpay refund id
     */
    default String createRefund(String razorpayPaymentId, long amountPaise, String receipt) {
        throw new UnsupportedOperationException("createRefund not supported by this client");
    }

    /** @return the Razorpay refund id if a refund with this receipt already exists for the payment, else null. */
    default String findRefundIdByReceipt(String razorpayPaymentId, String receipt) {
        throw new UnsupportedOperationException("findRefundIdByReceipt not supported by this client");
    }
}
