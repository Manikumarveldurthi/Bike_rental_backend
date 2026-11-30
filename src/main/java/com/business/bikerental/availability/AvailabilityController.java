package com.business.bikerental.availability;

import com.business.bikerental.availability.AvailabilityService.AvailableBike;
import com.business.bikerental.common.response.ApiResponse;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/availability")
public class AvailabilityController {
    private final AvailabilityService service;

    public AvailabilityController(AvailabilityService service) {
        this.service = service;
    }

    /** pickup / return are local business-time ISO strings, e.g. 2026-11-10T09:00. */
    @GetMapping("/search")
    public ApiResponse<List<AvailableBike>> search(
            @RequestParam("pickup") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime pickup,
            @RequestParam("return") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime returnAt,
            @RequestParam(value = "location", required = false) String location) {
        return ApiResponse.ok(service.search(service.toWindow(pickup, returnAt)));
    }
}
