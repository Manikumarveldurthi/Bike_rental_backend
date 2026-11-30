package com.business.bikerental.notification;

import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.common.response.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** Owner-only (under /api/v1/admin/**): delivery log, manual retry, and whitelisted settings editing. */
@RestController
@RequestMapping("/api/v1/admin")
public class NotificationAdminController {
    public record LogRow(long id, String channel, String recipient, String template, String status, int attempts,
                         String lastError, Instant createdAt, Instant sentAt) {}
    public record SettingRow(String key, String value, String description) {}
    public record SettingUpdate(@NotBlank String value) {}

    /** Only these keys are editable through the API; each has a validation pattern. */
    private static final Map<String, String> EDITABLE = Map.ofEntries(
            Map.entry("pricing.delivery_charge", "^\\d{1,6}(\\.\\d{1,2})?$"),
            Map.entry("pricing.tax_percent", "^\\d{1,2}(\\.\\d{1,2})?$"),
            Map.entry("payment.advance_percent", "^(100|[1-9]?\\d)$"),
            Map.entry("booking.hold_ttl_minutes", "^\\d{1,3}$"),
            Map.entry("booking.buffer_minutes", "^\\d{1,3}$"),
            Map.entry("booking.payment_window_minutes", "^\\d{1,3}$"),
            Map.entry("notify.delivery_reminder_hours", "^\\d{1,3}(,\\d{1,3})*$"),
            Map.entry("notify.return_reminder_hours", "^\\d{1,3}(,\\d{1,3})*$"),
            Map.entry("notify.overdue_after_minutes", "^\\d{1,4}$"),
            Map.entry("delivery.center_lat", "^-?\\d{1,2}(\\.\\d{1,6})?$"),
            Map.entry("delivery.center_lng", "^-?\\d{1,3}(\\.\\d{1,6})?$"),
            Map.entry("delivery.max_radius_km", "^\\d{1,3}(\\.\\d)?$"),
            Map.entry("business.legal_name", "^.{2,120}$"),
            Map.entry("business.address", "^.{5,300}$"),
            Map.entry("business.gstin", "^[0-9A-Z]{15}$"),
            Map.entry("business.contact_phone", "^[0-9+ -]{8,20}$"),
            Map.entry("business.contact_email", "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"),
            Map.entry("booking.documents_to_carry", "^.{3,400}$"),
            Map.entry("owner.whatsapp_number", "^\\d{10,15}$"),
            Map.entry("owner.email", "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"),
            Map.entry("cancel.paid_online_enabled", "^(true|false)$"),
            Map.entry("booking.require_verified_phone", "^(true|false)$"),
            Map.entry("otp.delivery", "^(WHATSAPP|EMAIL|BOTH)$"),
            Map.entry("cancel.refund_tiers", "^\\d{1,3}:(100|\\d{1,2})(,\\d{1,3}:(100|\\d{1,2}))*$"));
    private static final Set<String> STATUSES = Set.of("PENDING", "SENT", "DEAD");

    private final JdbcTemplate jdbc;

    public NotificationAdminController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/notifications")
    public ApiResponse<PageResult<LogRow>> logs(@RequestParam(required = false) String status,
                                                @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        page = PageResult.clampPage(page); size = PageResult.clampSize(size);
        String where = status != null && STATUSES.contains(status) ? " WHERE status = ?" : "";
        List<Object> args = new ArrayList<>();
        if (!where.isEmpty()) args.add(status);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM notification_logs" + where, Long.class, args.toArray());
        args.add(size); args.add(page * size);
        List<LogRow> rows = jdbc.query("SELECT id, channel, recipient, template, status, attempts, last_error, created_at, sent_at FROM notification_logs"
                        + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                (rs, i) -> new LogRow(rs.getLong("id"), rs.getString("channel"), mask(rs.getString("recipient")), rs.getString("template"),
                        rs.getString("status"), rs.getInt("attempts"), rs.getString("last_error"),
                        rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        rs.getObject("sent_at", LocalDateTime.class) == null ? null : rs.getObject("sent_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)),
                args.toArray());
        return ApiResponse.ok(new PageResult<>(rows, total == null ? 0 : total, page, size));
    }

    @PostMapping("/notifications/{id}/retry")
    public ApiResponse<String> retry(@PathVariable long id) {
        int n = jdbc.update("UPDATE notification_logs SET status = 'PENDING', attempts = 0, locked_until = NULL, next_attempt_at = ? WHERE id = ? AND status = 'DEAD'",
                LocalDateTime.now(ZoneOffset.UTC), id);
        if (n == 0) throw new ApiException(HttpStatus.CONFLICT, "NOT_RETRYABLE", "Only failed notifications can be retried");
        return ApiResponse.ok("QUEUED");
    }

    /** Every editable setting is listed, including ones with no value yet (so the owner can set them for the first time). */
    @GetMapping("/settings")
    public ApiResponse<List<SettingRow>> settings() {
        Map<String, SettingRow> stored = new java.util.HashMap<>();
        jdbc.query("SELECT setting_key, setting_value, description FROM business_settings", rs -> {
            stored.put(rs.getString("setting_key"), new SettingRow(rs.getString("setting_key"), rs.getString("setting_value"), rs.getString("description")));
        });
        List<SettingRow> out = new ArrayList<>();
        new java.util.TreeSet<>(EDITABLE.keySet()).forEach(k -> out.add(stored.getOrDefault(k, new SettingRow(k, "", null))));
        return ApiResponse.ok(out);
    }

    @PutMapping("/settings/{key}")
    public ApiResponse<String> update(org.springframework.security.core.Authentication auth, @PathVariable String key, @Valid @RequestBody SettingUpdate req) {
        String pattern = EDITABLE.get(key);
        if (pattern == null) throw new ApiException(HttpStatus.NOT_FOUND, "SETTING_NOT_EDITABLE", "Unknown setting");
        if (!req.value().trim().matches(pattern)) throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VALUE", "Invalid value for " + key);
        jdbc.update("""
                INSERT INTO business_settings (setting_key, setting_value, updated_by) VALUES (?,?,?)
                ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), updated_by = VALUES(updated_by), updated_at = CURRENT_TIMESTAMP(6)""",
                key, req.value().trim(), (Long) auth.getPrincipal());
        return ApiResponse.ok("SAVED");
    }

    /** Phone numbers are personal data: show the owner only the tail. Emails are shown as-is. */
    static String mask(String recipient) {
        return recipient.contains("@") || recipient.length() < 6 ? recipient : "•••" + recipient.substring(recipient.length() - 4);
    }
}
