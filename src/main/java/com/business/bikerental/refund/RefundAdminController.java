package com.business.bikerental.refund;

import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.refund.RefundService.Overview;
import com.business.bikerental.refund.RefundService.RefundRow;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Owner-only (everything under /api/v1/admin/** requires ROLE_ADMIN). */
@RestController
@RequestMapping("/api/v1/admin/refunds")
public class RefundAdminController {
    private final RefundService refunds;

    public RefundAdminController(RefundService refunds) {
        this.refunds = refunds;
    }

    @GetMapping
    public ApiResponse<Overview> list() {
        return ApiResponse.ok(refunds.list());
    }

    @PostMapping("/{id}/retry")
    public ApiResponse<RefundRow> retry(@PathVariable long id) {
        return ApiResponse.ok(refunds.retry(id));
    }

    /** Refund, in full, a payment that arrived after its reservation had expired. */
    @PostMapping("/payments/{paymentId}")
    public ApiResponse<RefundRow> refundPayment(Authentication auth, @PathVariable long paymentId) {
        return ApiResponse.ok(refunds.refundRequiredPayment(paymentId, (Long) auth.getPrincipal()));
    }
}
