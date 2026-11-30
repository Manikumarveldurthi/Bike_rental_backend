package com.business.bikerental.payment;

import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.payment.PaymentDtos.*;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {
    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/create-order")
    public ApiResponse<CreateOrderResponse> createOrder(Authentication auth, @Valid @RequestBody CreateOrderRequest req) {
        return ApiResponse.ok(payments.createOrder((Long) auth.getPrincipal(), req.reference()));
    }

    @PostMapping("/verify")
    public ApiResponse<String> verify(Authentication auth, @Valid @RequestBody VerifyRequest req) {
        payments.verify((Long) auth.getPrincipal(), req);
        return ApiResponse.ok("VERIFIED");
    }

    /** Public endpoint authenticated solely by the HMAC signature over the raw body. */
    @PostMapping("/webhook")
    public ApiResponse<String> webhook(@RequestBody String rawBody,
                                       @RequestHeader(value = "X-Razorpay-Signature", required = false) String signature,
                                       @RequestHeader(value = "X-Razorpay-Event-Id", required = false) String eventId) {
        if (!payments.handleWebhook(rawBody, signature, eventId)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Invalid signature");
        }
        return ApiResponse.ok("OK");
    }

    @GetMapping("/history")
    public ApiResponse<List<PaymentView>> history(Authentication auth) {
        return ApiResponse.ok(payments.history((Long) auth.getPrincipal()));
    }
}
