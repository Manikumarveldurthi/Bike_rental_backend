package com.business.bikerental.delivery;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.delivery.DeliveryStateMachine.Status;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeliveryService {
    public record DeliveryView(String reference, String customerName, String customerPhone, String bikeName,
                               boolean deliveryRequested, String address, String mapsUrl, String instructions,
                               java.time.Instant pickup, @JsonProperty("return") java.time.Instant returnAt,
                               String status, Long staffUserId, String staffName,
                               BigDecimal totalAmount, BigDecimal balanceAmount, List<String> nextStatuses) {}

    private record Row(Long id, String bookingStatus, String fulfilment, boolean delivery, Long staffId) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final NotificationService notifications;

    public DeliveryService(JdbcTemplate jdbc, AuditService audit, NotificationService notifications) {
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Admins see every active job; staff see ONLY jobs assigned to them (address/phone are personal data). */
    @Transactional(readOnly = true)
    public List<DeliveryView> list(Long actorId, boolean admin, String statusFilter) {
        StringBuilder sql = new StringBuilder("""
                SELECT b.reference, b.customer_name, b.customer_phone, m.name AS bike_name, b.delivery_requested,
                       b.delivery_address, b.delivery_lat, b.delivery_lng, b.delivery_instructions, b.start_at, b.end_at,
                       b.fulfilment_status, d.staff_user_id, su.full_name AS staff_name, b.total_amount, b.balance_amount
                FROM bookings b JOIN bike_models m ON m.id = b.model_id
                LEFT JOIN delivery_assignments d ON d.booking_id = b.id
                LEFT JOIN users su ON su.id = d.staff_user_id
                WHERE b.status = 'CONFIRMED' AND b.fulfilment_status <> 'COMPLETED'""");
        List<Object> args = new ArrayList<>();
        if (!admin) { sql.append(" AND d.staff_user_id = ?"); args.add(actorId); }
        if (statusFilter != null && !statusFilter.isBlank()) { sql.append(" AND b.fulfilment_status = ?"); args.add(statusFilter); }
        sql.append(" ORDER BY b.start_at LIMIT 200");
        return jdbc.query(sql.toString(), (rs, i) -> {
            boolean del = rs.getBoolean("delivery_requested");
            Status st = Status.valueOf(rs.getString("fulfilment_status"));
            return new DeliveryView(rs.getString("reference"), rs.getString("customer_name"), rs.getString("customer_phone"),
                    rs.getString("bike_name"), del, rs.getString("delivery_address"),
                    DeliveryStateMachine.mapsUrl(rs.getBigDecimal("delivery_lat"), rs.getBigDecimal("delivery_lng"), rs.getString("delivery_address")),
                    rs.getString("delivery_instructions"),
                    rs.getObject("start_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    rs.getObject("end_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                    st.name(), (Long) rs.getObject("staff_user_id"), rs.getString("staff_name"),
                    rs.getBigDecimal("total_amount"), rs.getBigDecimal("balance_amount"),
                    DeliveryStateMachine.actionable(st, del, admin).stream().map(Enum::name).sorted().toList());
        }, args.toArray());
    }

    @Transactional
    public void assign(Long adminId, String reference, Long staffUserId) {
        Row r = lock(reference);
        Status cur = Status.valueOf(r.fulfilment());
        if (cur != Status.CONFIRMED && cur != Status.ASSIGNED && cur != Status.FAILED_DELIVERY) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Cannot assign a booking that is " + cur);
        }
        Integer ok = jdbc.queryForObject("""
                SELECT COUNT(*) FROM users u JOIN user_roles ur ON ur.user_id = u.id JOIN roles ro ON ro.id = ur.role_id
                WHERE u.id = ? AND u.enabled = 1 AND ro.name = 'STAFF'""", Integer.class, staffUserId);
        if (ok == null || ok == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NOT_STAFF", "Selected user is not an active staff member");
        }
        jdbc.update("""
                INSERT INTO delivery_assignments (booking_id, staff_user_id, assigned_by) VALUES (?,?,?)
                ON DUPLICATE KEY UPDATE staff_user_id = VALUES(staff_user_id), assigned_by = VALUES(assigned_by), assigned_at = CURRENT_TIMESTAMP(6)""",
                r.id(), staffUserId, adminId);
        jdbc.update("UPDATE bookings SET fulfilment_status = 'ASSIGNED' WHERE id = ?", r.id());
        history(r.id(), cur.name(), "ASSIGNED", adminId, "Assigned to staff #" + staffUserId);
        audit.log(adminId, "DELIVERY_ASSIGNED", "BOOKING", reference, Map.of("staffUserId", staffUserId));
    }

    @Transactional
    public void updateStatus(Long actorId, boolean admin, String reference, String target, String note) {
        Status to;
        try { to = Status.valueOf(target); }
        catch (IllegalArgumentException | NullPointerException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_STATUS", "Unknown status");
        }
        if (to == Status.ASSIGNED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "USE_ASSIGN", "Use the assign action to assign staff");
        }
        Row r = lock(reference);
        if (!admin && !actorId.equals(r.staffId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "Delivery not found");   // don't reveal others' jobs
        }
        if (!admin && !DeliveryStateMachine.STAFF_ALLOWED.contains(to)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Only the owner can set this status");
        }
        Status cur = Status.valueOf(r.fulfilment());
        if (!DeliveryStateMachine.allowed(cur, to, r.delivery())) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_TRANSITION", "Cannot move from " + cur + " to " + to);
        }
        jdbc.update("UPDATE bookings SET fulfilment_status = ? WHERE id = ?", to.name(), r.id());
        if (to == Status.COMPLETED) {
            jdbc.update("UPDATE bookings SET status = 'COMPLETED' WHERE id = ?", r.id());
            jdbc.update("INSERT INTO booking_status_history (booking_id, from_status, to_status, changed_by, note) VALUES (?, 'CONFIRMED', 'COMPLETED', ?, ?)",
                    r.id(), actorId, note);
        }
        history(r.id(), cur.name(), to.name(), actorId, note);
        audit.log(actorId, "DELIVERY_STATUS", "BOOKING", reference, Map.of("from", cur.name(), "to", to.name()));
        if (to == Status.DELIVERED) notifications.notify(NotificationType.DELIVERED, r.id(), null);
        if (to == Status.FAILED_DELIVERY) notifications.notify(NotificationType.FAILED_DELIVERY_OWNER, r.id(), "T" + System.currentTimeMillis() / 60000);
    }

    private Row lock(String reference) {
        return jdbc.query("""
                SELECT b.id, b.status, b.fulfilment_status, b.delivery_requested, d.staff_user_id
                FROM bookings b LEFT JOIN delivery_assignments d ON d.booking_id = b.id
                WHERE b.reference = ? FOR UPDATE OF b""",
                (rs, i) -> new Row(rs.getLong("id"), rs.getString("status"), rs.getString("fulfilment_status"),
                        rs.getBoolean("delivery_requested"), (Long) rs.getObject("staff_user_id")), reference)
                .stream().findFirst()
                .filter(r -> "CONFIRMED".equals(r.bookingStatus()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DELIVERY_NOT_FOUND", "Delivery not found"));
    }

    private void history(Long bookingId, String from, String to, Long by, String note) {
        jdbc.update("INSERT INTO delivery_status_history (booking_id, from_status, to_status, changed_by, note) VALUES (?,?,?,?,?)",
                bookingId, from, to, by, note);
    }
}
