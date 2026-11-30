package com.business.bikerental.booking;

import com.business.bikerental.availability.AvailabilityService;
import com.business.bikerental.booking.HoldDtos.*;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/bookings")
public class HoldController {
    private final HoldService holds;
    private final AvailabilityService availability;

    public HoldController(HoldService holds, AvailabilityService availability) {
        this.holds = holds;
        this.availability = availability;
    }

    @PostMapping("/holds")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<HoldResponse> create(Authentication auth,
                                            @RequestHeader("Idempotency-Key") String idempotencyKey,
                                            @Valid @RequestBody HoldRequest req) {
        if (idempotencyKey.length() < 8 || idempotencyKey.length() > 64) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_IDEMPOTENCY_KEY", "Idempotency-Key must be 8-64 characters");
        }
        var window = availability.toWindow(req.pickup(), req.returnAt());
        return ApiResponse.ok(holds.createHold((Long) auth.getPrincipal(), idempotencyKey, req.modelId(), window));
    }
}
