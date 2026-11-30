package com.business.bikerental.pricing;

import com.business.bikerental.availability.AvailabilityService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.coupon.CouponService;
import com.business.bikerental.pricing.PriceCalculator.Quote;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/pricing")
public class PricingController {
    public record QuoteRequest(@NotNull Long modelId, @NotNull LocalDateTime pickup,
                               @NotNull @JsonProperty("return") LocalDateTime returnAt, boolean delivery,
                               @jakarta.validation.constraints.Size(max = 30) String couponCode) {}

    private final PricingService pricing;
    private final AvailabilityService availability;
    private final CouponService coupons;

    public PricingController(PricingService pricing, AvailabilityService availability, CouponService coupons) {
        this.pricing = pricing;
        this.availability = availability;
        this.coupons = coupons;
    }

    @PostMapping("/quote")
    public ApiResponse<Quote> quote(Authentication auth, @Valid @RequestBody QuoteRequest req) {
        var window = availability.toWindow(req.pickup(), req.returnAt());
        Quote base = pricing.quote(req.modelId(), window, req.delivery());
        if (req.couponCode() == null || req.couponCode().isBlank()) return ApiResponse.ok(base);
        // A coupon is personal (per-customer limits), so it needs a signed-in customer. This is a preview; booking re-checks it under a lock.
        if (auth == null || !(auth.getPrincipal() instanceof Long userId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COUPON_LOGIN_REQUIRED", "Please log in to use a coupon");
        }
        var applied = coupons.evaluate(userId, req.couponCode(), base.rentalAmount().add(base.deliveryAmount()), false);
        return ApiResponse.ok(pricing.quote(req.modelId(), window, req.delivery(), applied.discount()));
    }
}
