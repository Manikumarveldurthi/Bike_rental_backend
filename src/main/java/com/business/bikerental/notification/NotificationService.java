package com.business.bikerental.notification;

import com.business.bikerental.alert.AdminAlertService;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.notification.NotificationType.Audience;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Enqueues notifications. It only INSERTs rows, in the caller's transaction, so a booking confirmation and its
 * messages commit or roll back together. Sending happens later in NotificationDispatcher.
 * (dedupe_key is UNIQUE: re-running a reminder job or replaying a webhook can never queue a message twice.)
 */
@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    static final String DEFAULT_DOCUMENTS = "Original driving licence valid for two-wheelers; Aadhaar card or another government photo ID; This booking confirmation or invoice";

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;
    private final ObjectMapper mapper;
    private final AdminAlertService alerts;

    public NotificationService(JdbcTemplate jdbc, BusinessSettings settings, ObjectMapper mapper, AdminAlertService alerts) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.mapper = mapper;
        this.alerts = alerts;
    }

    /** @param variant distinguishes repeatable events (e.g. "H24" for the 24-hour reminder); same variant => sent once. */
    @Transactional
    public void notify(NotificationType type, long bookingId, String variant) {
        Map<String, String> vars = variablesFor(bookingId);
        if (vars == null) return;
        // Every owner-facing event also becomes an on-screen/ringing alert in the admin panel (independent of owner email/WhatsApp settings).
        if (type.audience() == Audience.OWNER) alerts.raise(type, bookingId, variant, vars);
        String json;
        try {
            json = mapper.writeValueAsString(vars);
        } catch (JsonProcessingException e) {
            log.error("Cannot serialise notification variables for booking {}", bookingId, e);
            return;
        }
        boolean customer = type.audience() == Audience.CUSTOMER;
        if (type.hasWhatsapp()) {
            enqueue(type, bookingId, variant, "WHATSAPP", customer ? "91" + vars.get("phone") : digits(settings.get("owner.whatsapp_number")), json);
        }
        if (type.hasEmail()) {
            enqueue(type, bookingId, variant, "EMAIL", customer ? vars.get("email") : settings.get("owner.email"), json);
        }
    }

    /** Email-only message not tied to a booking (account links). dedupeKey must be unique per message. */
    @Transactional
    public void notifyEmail(NotificationType type, String recipient, Map<String, String> vars, String dedupeKey) {
        String json;
        try {
            json = mapper.writeValueAsString(vars);
        } catch (JsonProcessingException e) {
            log.error("Cannot serialise notification variables", e);
            return;
        }
        jdbc.update("""
                INSERT INTO notification_logs (dedupe_key, channel, recipient, template, payload, booking_id, status, next_attempt_at)
                VALUES (?, 'EMAIL', ?, ?, ?, NULL, 'PENDING', ?) ON DUPLICATE KEY UPDATE id = id""",
                dedupeKey, recipient.trim(), type.name(), json, LocalDateTime.now(ZoneOffset.UTC));
    }

    /** WhatsApp-only message not tied to a booking (mobile verification code). recipient = country code + number. */
    @Transactional
    public void notifyWhatsapp(NotificationType type, String recipient, Map<String, String> vars, String dedupeKey) {
        String json;
        try {
            json = mapper.writeValueAsString(vars);
        } catch (JsonProcessingException e) {
            log.error("Cannot serialise notification variables", e);
            return;
        }
        jdbc.update("""
                INSERT INTO notification_logs (dedupe_key, channel, recipient, template, payload, booking_id, status, next_attempt_at)
                VALUES (?, 'WHATSAPP', ?, ?, ?, NULL, 'PENDING', ?) ON DUPLICATE KEY UPDATE id = id""",
                dedupeKey, recipient.trim(), type.name(), json, LocalDateTime.now(ZoneOffset.UTC));
    }

    private void enqueue(NotificationType type, long bookingId, String variant, String channel, String recipient, String json) {
        if (recipient == null || recipient.isBlank()) return;      // e.g. owner contact not configured yet
        String key = type.name() + ":" + bookingId + ":" + (variant == null ? "-" : variant) + ":" + channel;
        jdbc.update("""
                INSERT INTO notification_logs (dedupe_key, channel, recipient, template, payload, booking_id, status, next_attempt_at)
                VALUES (?,?,?,?,?,?,'PENDING',?) ON DUPLICATE KEY UPDATE id = id""",
                key, channel, recipient.trim(), type.name(), json, bookingId, LocalDateTime.now(ZoneOffset.UTC));
    }

    private Map<String, String> variablesFor(long bookingId) {
        var rows = jdbc.query("""
                SELECT b.reference, b.customer_name, b.customer_phone, b.customer_email, b.start_at, b.end_at, b.total_amount,
                       b.advance_amount, b.balance_amount, b.delivery_requested, b.delivery_address, b.delivery_lat, b.delivery_lng, m.name AS bike
                FROM bookings b JOIN bike_models m ON m.id = b.model_id WHERE b.id = ?""", (rs, i) -> {
            ZoneId zone = settings.zone();
            var start = rs.getObject("start_at", LocalDateTime.class).atZone(ZoneOffset.UTC).withZoneSameInstant(zone);
            var end = rs.getObject("end_at", LocalDateTime.class).atZone(ZoneOffset.UTC).withZoneSameInstant(zone);
            BigDecimal total = rs.getBigDecimal("total_amount"), adv = rs.getBigDecimal("advance_amount"), bal = rs.getBigDecimal("balance_amount");
            String address = rs.getString("delivery_address");
            boolean delivery = rs.getBoolean("delivery_requested");
            String maps = delivery ? com.business.bikerental.delivery.DeliveryStateMachine.mapsUrl(
                    rs.getBigDecimal("delivery_lat"), rs.getBigDecimal("delivery_lng"), address) : null;
            Map<String, String> v = new LinkedHashMap<>();
            v.put("reference", rs.getString("reference"));
            v.put("name", rs.getString("customer_name"));
            v.put("phone", rs.getString("customer_phone"));
            v.put("email", rs.getString("customer_email"));
            v.put("bike", rs.getString("bike"));
            v.put("pickupDate", DATE.format(start));
            v.put("pickupTime", TIME.format(start));
            v.put("returnDate", DATE.format(end));
            v.put("returnTime", TIME.format(end));
            String shop = settings.get("business.address");
            v.put("location", delivery ? address : (shop == null || shop.isBlank() ? "Shop pickup" : "Shop pickup - " + shop.trim()));
            v.put("mapsLink", maps == null ? "Shop pickup" : maps);
            v.put("amount", "Rs. " + total.stripTrailingZeros().toPlainString());
            v.put("payStatus", bal.signum() == 0 ? "Paid in full (Rs. " + adv.stripTrailingZeros().toPlainString() + ")"
                    : "Advance paid Rs. " + adv.stripTrailingZeros().toPlainString() + ", balance Rs. " + bal.stripTrailingZeros().toPlainString());
            v.put("city", settings.get("business.city") == null ? "" : settings.get("business.city"));
            // Documents the customer must carry: owner-editable (Admin -> Settings), ';' separated.
            String docs = settings.get("booking.documents_to_carry");
            List<String> items = Arrays.stream((docs == null || docs.isBlank() ? DEFAULT_DOCUMENTS : docs).split(";"))
                    .map(String::trim).filter(x -> !x.isEmpty()).toList();
            v.put("documents", String.join("; ", items));                                              // one line, for WhatsApp
            v.put("documentsList", items.stream().map(x -> "- " + x).collect(Collectors.joining("\n")));   // bullet lines, for email
            return v;
        }, bookingId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static String digits(String s) { return s == null ? null : s.replaceAll("\\D", ""); }
}
