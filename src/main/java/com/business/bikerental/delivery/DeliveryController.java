package com.business.bikerental.delivery;

import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.delivery.DeliveryService.DeliveryView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class DeliveryController {
    public record AssignRequest(@NotBlank String reference, @NotNull Long staffUserId) {}
    public record StatusRequest(@NotBlank String status, @Size(max = 255) String note) {}

    private final DeliveryService deliveries;

    public DeliveryController(DeliveryService deliveries) {
        this.deliveries = deliveries;
    }

    // ---- owner ----
    @GetMapping("/admin/deliveries")
    public ApiResponse<List<DeliveryView>> adminList(Authentication a, @RequestParam(required = false) String status) {
        return ApiResponse.ok(deliveries.list(uid(a), true, status));
    }

    @PostMapping("/admin/deliveries/assign")
    public ApiResponse<String> assign(Authentication a, @Valid @RequestBody AssignRequest req) {
        deliveries.assign(uid(a), req.reference(), req.staffUserId());
        return ApiResponse.ok("ASSIGNED");
    }

    @PutMapping("/admin/deliveries/{reference}/status")
    public ApiResponse<String> adminStatus(Authentication a, @PathVariable String reference, @Valid @RequestBody StatusRequest req) {
        deliveries.updateStatus(uid(a), true, reference, req.status(), req.note());
        return ApiResponse.ok(req.status());
    }

    // ---- delivery staff (own jobs only; enforced in the service, not just here) ----
    @GetMapping("/staff/deliveries")
    public ApiResponse<List<DeliveryView>> myList(Authentication a, @RequestParam(required = false) String status) {
        return ApiResponse.ok(deliveries.list(uid(a), false, status));
    }

    @PutMapping("/staff/deliveries/{reference}/status")
    public ApiResponse<String> staffStatus(Authentication a, @PathVariable String reference, @Valid @RequestBody StatusRequest req) {
        deliveries.updateStatus(uid(a), false, reference, req.status(), req.note());
        return ApiResponse.ok(req.status());
    }

    private static Long uid(Authentication a) { return (Long) a.getPrincipal(); }
}
