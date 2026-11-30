package com.business.bikerental.payment;

import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.time.Instant;

public final class PaymentDtos {
    private PaymentDtos() {}

    public record CreateOrderRequest(@NotBlank String reference) {}

    public record CreateOrderResponse(String orderId, long amountPaise, String currency, String keyId, String bookingReference) {}

    public record VerifyRequest(@NotBlank String orderId, @NotBlank String paymentId, @NotBlank String signature) {}

    public record PaymentView(long id, String bookingReference, BigDecimal amount, String status, Instant createdAt) {}
}
