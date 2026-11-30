package com.business.bikerental.admin;

import com.business.bikerental.admin.AdminQueryService.*;
import com.business.bikerental.admin.BikeAdminService.*;
import com.business.bikerental.admin.StaffService.StaffRow;
import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.common.response.PageResult;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Owner-only (SecurityConfig: /api/v1/admin/** requires ROLE_ADMIN). */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminController {
    public record ModelRequest(@NotNull Long categoryId, @NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 60) String brand,
                               @Min(1) int engineCc, @NotBlank String transmission, String fuelType, java.math.BigDecimal mileageKmpl,
                               String description, @NotNull @DecimalMin("0") java.math.BigDecimal pricePerDay,
                               @DecimalMin("0") java.math.BigDecimal securityDeposit, Boolean active) {
        ModelInput toInput() { return new ModelInput(categoryId, name, brand, engineCc, transmission, fuelType, mileageKmpl, description, pricePerDay, securityDeposit, active); }
    }
    public record UnitRequest(@NotNull Long modelId, @NotBlank @Size(max = 20) String registrationNo) {}
    public record StatusRequest(@NotBlank String status) {}
    public record BlockRequest(@NotNull LocalDateTime start, @NotNull @JsonProperty("end") LocalDateTime end, @Size(max = 255) String reason) {}
    public record StaffRequest(@NotBlank @Size(max = 120) String fullName, @NotBlank @Email String email,
                               @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$") String phone, @NotBlank @Size(min = 10, max = 72) String password) {}
    public record ActiveRequest(boolean active) {}

    private final AdminQueryService queries;
    private final BikeAdminService bikes;
    private final StaffService staff;

    public AdminController(AdminQueryService queries, BikeAdminService bikes, StaffService staff) {
        this.queries = queries;
        this.bikes = bikes;
        this.staff = staff;
    }

    @GetMapping("/dashboard")
    public ApiResponse<Map<String, Object>> dashboard() { return ApiResponse.ok(queries.dashboard()); }

    @GetMapping("/bookings")
    public ApiResponse<PageResult<BookingRow>> bookings(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                                        @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(queries.bookings(q, status, page, size));
    }

    @GetMapping("/bookings/{reference}")
    public ApiResponse<BookingRow> booking(@PathVariable String reference) { return ApiResponse.ok(queries.booking(reference)); }

    @GetMapping("/customers")
    public ApiResponse<PageResult<CustomerRow>> customers(@RequestParam(required = false) String q,
                                                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(queries.customers(q, page, size));
    }

    @GetMapping("/bikes")
    public ApiResponse<List<UnitRow>> units() { return ApiResponse.ok(bikes.units()); }

    @PostMapping("/bikes/models")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> createModel(Authentication a, @Valid @RequestBody ModelRequest req) { return ApiResponse.ok(bikes.createModel(uid(a), req.toInput())); }

    @PutMapping("/bikes/models/{id}")
    public ApiResponse<String> updateModel(Authentication a, @PathVariable long id, @Valid @RequestBody ModelRequest req) {
        bikes.updateModel(uid(a), id, req.toInput());
        return ApiResponse.ok("UPDATED");
    }

    @PostMapping("/bikes")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> createUnit(Authentication a, @Valid @RequestBody UnitRequest req) { return ApiResponse.ok(bikes.createUnit(uid(a), req.modelId(), req.registrationNo())); }

    @PutMapping("/bikes/{id}/status")
    public ApiResponse<Map<String, Integer>> setStatus(Authentication a, @PathVariable long id, @Valid @RequestBody StatusRequest req) {
        return ApiResponse.ok(Map.of("upcomingBookingsAffected", bikes.setStatus(uid(a), id, req.status())));
    }

    @PostMapping("/bikes/{id}/blocks")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> block(Authentication a, @PathVariable long id, @Valid @RequestBody BlockRequest req) {
        return ApiResponse.ok(bikes.block(uid(a), id, req.start(), req.end(), req.reason()));
    }

    @DeleteMapping("/bikes/blocks/{blockId}")
    public ApiResponse<String> unblock(Authentication a, @PathVariable long blockId) {
        bikes.unblock(uid(a), blockId);
        return ApiResponse.ok("UNBLOCKED");
    }

    @GetMapping("/staff")
    public ApiResponse<List<StaffRow>> staffList() { return ApiResponse.ok(staff.list()); }

    @PostMapping("/staff")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> createStaff(Authentication a, @Valid @RequestBody StaffRequest req) {
        return ApiResponse.ok(staff.create(uid(a), req.fullName(), req.email(), req.phone(), req.password()));
    }

    @PutMapping("/staff/{id}/active")
    public ApiResponse<String> setActive(Authentication a, @PathVariable long id, @RequestBody ActiveRequest req) {
        staff.setActive(uid(a), id, req.active());
        return ApiResponse.ok(req.active() ? "ACTIVE" : "INACTIVE");
    }

    private static Long uid(Authentication a) { return (Long) a.getPrincipal(); }
}
