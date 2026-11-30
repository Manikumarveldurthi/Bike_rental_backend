package com.business.bikerental.alert;

import com.business.bikerental.alert.AdminAlertService.Alert;
import com.business.bikerental.common.response.ApiResponse;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Owner only (everything under /api/v1/admin/** requires ROLE_ADMIN). The admin panel polls /pending every few seconds. */
@RestController
@RequestMapping("/api/v1/admin/alerts")
public class AdminAlertController {
    private final AdminAlertService alerts;

    public AdminAlertController(AdminAlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping("/pending")
    public ApiResponse<List<Alert>> pending() {
        return ApiResponse.ok(alerts.pending());
    }

    @GetMapping("/recent")
    public ApiResponse<List<Alert>> recent(@RequestParam(defaultValue = "100") int limit) {
        return ApiResponse.ok(alerts.recent(limit));
    }

    @PostMapping("/{id}/ack")
    public ApiResponse<Void> ack(Authentication auth, @PathVariable long id) {
        alerts.acknowledge(id, (Long) auth.getPrincipal());
        return ApiResponse.ok(null);
    }

    @PostMapping("/ack-all")
    public ApiResponse<Integer> ackAll(Authentication auth) {
        return ApiResponse.ok(alerts.acknowledgeAll((Long) auth.getPrincipal()));
    }
}
