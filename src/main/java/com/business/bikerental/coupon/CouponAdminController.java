package com.business.bikerental.coupon;

import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.coupon.CouponService.CreateRequest;
import com.business.bikerental.coupon.CouponService.Row;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Owner-only (/api/v1/admin/** requires ROLE_ADMIN). Coupons are never deleted: disable them, so past bookings keep their history. */
@RestController
@RequestMapping("/api/v1/admin/coupons")
public class CouponAdminController {
    public record ActiveRequest(boolean active) {}

    private final CouponService coupons;

    public CouponAdminController(CouponService coupons) {
        this.coupons = coupons;
    }

    @GetMapping
    public ApiResponse<List<Row>> list() {
        return ApiResponse.ok(coupons.list());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Void> create(@Valid @RequestBody CreateRequest req) {
        coupons.create(req);
        return ApiResponse.ok(null);
    }

    @PutMapping("/{id}/active")
    public ApiResponse<Void> setActive(@PathVariable long id, @RequestBody ActiveRequest req) {
        coupons.setActive(id, req.active());
        return ApiResponse.ok(null);
    }
}
