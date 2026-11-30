package com.business.bikerental.alert;

import com.business.bikerental.notification.NotificationType;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Alerts the owner sees and hears in the admin panel. Raising one can never break the booking/payment that caused it. */
@Service
public class AdminAlertService {
    private static final Logger log = LoggerFactory.getLogger(AdminAlertService.class);

    public record Alert(long id, String type, String priority, String title, String body, Long bookingId, String reference,
                        Instant createdAt, Instant acknowledgedAt) {}

    private final JdbcTemplate jdbc;

    public AdminAlertService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Called from NotificationService for every owner-facing notification, inside the caller's transaction. It is deliberately NOT
     * @Transactional itself and swallows its own errors: if it fails, the booking confirmation must still commit.
     */
    public void raise(NotificationType type, long bookingId, String variant, Map<String, String> vars) {
        try {
            var t = AlertText.of(type, vars);
            String key = type.name() + ":" + bookingId + ":" + (variant == null ? "" : variant);
            jdbc.update("""
                    INSERT INTO admin_alerts (dedupe_key, type, priority, title, body, booking_id, reference, created_at)
                    VALUES (?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id = id""",
                    key, type.name(), t.priority(), cut(t.title(), 120), cut(t.body(), 400), bookingId, vars.get("reference"),
                    LocalDateTime.now(ZoneOffset.UTC));
        } catch (RuntimeException e) {
            log.error("Could not raise admin alert {} for booking {}", type, bookingId, e);
        }
    }

    /** Everything not yet acknowledged, oldest first (the order they should be dealt with). */
    public List<Alert> pending() {
        return jdbc.query("SELECT * FROM admin_alerts WHERE acknowledged_at IS NULL ORDER BY id LIMIT 50", this::map);
    }

    public List<Alert> recent(int limit) {
        return jdbc.query("SELECT * FROM admin_alerts ORDER BY id DESC LIMIT ?", this::map, Math.max(1, Math.min(limit, 200)));
    }

    /** Idempotent: acknowledging an already-acknowledged alert (e.g. on the other phone) is not an error. */
    public void acknowledge(long id, Long userId) {
        jdbc.update("UPDATE admin_alerts SET acknowledged_at = ?, acknowledged_by = ? WHERE id = ? AND acknowledged_at IS NULL",
                LocalDateTime.now(ZoneOffset.UTC), userId, id);
    }

    public int acknowledgeAll(Long userId) {
        return jdbc.update("UPDATE admin_alerts SET acknowledged_at = ?, acknowledged_by = ? WHERE acknowledged_at IS NULL",
                LocalDateTime.now(ZoneOffset.UTC), userId);
    }

    private Alert map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        LocalDateTime ack = rs.getObject("acknowledged_at", LocalDateTime.class);
        return new Alert(rs.getLong("id"), rs.getString("type"), rs.getString("priority"), rs.getString("title"), rs.getString("body"),
                (Long) rs.getObject("booking_id"), rs.getString("reference"),
                rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC), ack == null ? null : ack.toInstant(ZoneOffset.UTC));
    }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
