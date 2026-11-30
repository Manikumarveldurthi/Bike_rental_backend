package com.business.bikerental.refund;

import com.business.bikerental.booking.BookingDtos.BookingView;
import com.business.bikerental.booking.BookingService;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Cancelling a booking. Unpaid bookings keep the existing free-cancel path. Paid bookings follow the owner's tiers
 * (Admin -> Settings: cancel.refund_tiers) and only when cancel.paid_online_enabled = true; an admin can always cancel
 * a booking that has not gone out for delivery, optionally overriding the refund percent.
 */
@Service
public class CancellationService {
    private static final Logger log = LoggerFactory.getLogger(CancellationService.class);
    /** Once a bike is out for delivery or with the customer, cancelling is a support/handover matter, not a button. */
    private static final Set<String> CUSTOMER_STAGES = Set.of("CONFIRMED");
    private static final Set<String> ADMIN_STAGES = Set.of("CONFIRMED", "ASSIGNED", "FAILED_DELIVERY");
    private static final String CONTACT = "Please contact support to cancel this booking.";

    public record CancelRequest(@Size(max = 255) String reason, @Min(0) @Max(100) Integer refundPercent) {}
    public record Quote(boolean allowed, String message, BigDecimal paidAmount, int refundPercent, BigDecimal refundAmount) {}
    public record RefundStatus(BigDecimal amount, Integer percent, String status) {}

    private record Row(long id, long userId, String status, String fulfilment, LocalDateTime start, String name, String email) {}
    private record Eval(boolean allowed, String message, long paymentId, BigDecimal paid, int percent, BigDecimal refund) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;
    private final BookingService bookings;
    private final RefundService refunds;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public CancellationService(JdbcTemplate jdbc, BusinessSettings settings, BookingService bookings, RefundService refunds,
                               NotificationService notifications, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.bookings = bookings;
        this.refunds = refunds;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
    }

    /** What would happen if this booking were cancelled right now. Shown to the customer before they confirm. */
    public Quote quote(String reference, Long userId, boolean admin) {
        Row b = load(reference, userId, admin, false);
        if ("PENDING_PAYMENT".equals(b.status())) return new Quote(true, null, BigDecimal.ZERO, 0, BigDecimal.ZERO);
        Eval e = evaluate(b, admin, null);
        return new Quote(e.allowed(), e.message(), e.paid(), e.percent(), e.refund());
    }

    public BookingView cancel(String reference, Long userId, boolean admin, CancelRequest req) {
        Row peek = load(reference, userId, admin, false);
        if ("PENDING_PAYMENT".equals(peek.status())) return bookings.cancelUnpaid(reference, userId, admin);

        Integer override = admin && req != null ? req.refundPercent() : null;
        String reason = req == null || req.reason() == null || req.reason().isBlank() ? null : req.reason().trim();
        Long refundId = tx.execute(st -> {
            Row b = load(reference, userId, admin, true);                          // row lock: two cancels cannot both win
            Eval e = evaluate(b, admin, override);
            if (!e.allowed()) throw new ApiException(HttpStatus.CONFLICT, "CANCELLATION_REQUIRES_REVIEW", e.message());

            jdbc.update("UPDATE bookings SET status = 'CANCELLED', fulfilment_status = 'CANCELLED', cancelled_at = ?, cancelled_by = ?, cancel_reason = ? WHERE id = ?",
                    LocalDateTime.now(ZoneOffset.UTC), userId, reason, b.id());
            jdbc.update("DELETE FROM bike_occupancy WHERE source_type = 'BOOKING' AND source_id = ?", b.id());   // the bike is bookable again
            jdbc.update("INSERT INTO booking_status_history (booking_id, from_status, to_status, changed_by, note) VALUES (?,?,?,?,?)",
                    b.id(), "CONFIRMED", "CANCELLED", userId, admin ? "Cancelled by admin" : "Cancelled by customer");
            jdbc.update("INSERT INTO delivery_status_history (booking_id, from_status, to_status, changed_by, note) VALUES (?,?,?,?,?)",
                    b.id(), b.fulfilment(), "CANCELLED", userId, "Booking cancelled");

            Long rid = null;
            if (e.refund().signum() > 0) {
                rid = refunds.create(e.paymentId(), b.id(), e.refund(), e.percent(), reason, userId);
                String bike = jdbc.queryForObject("SELECT m.name FROM bookings x JOIN bike_models m ON m.id = x.model_id WHERE x.id = ?", String.class, b.id());
                Map<String, String> vars = new LinkedHashMap<>();
                vars.put("name", b.name());
                vars.put("reference", reference);
                vars.put("bike", bike);
                vars.put("refundAmount", "Rs. " + e.refund().stripTrailingZeros().toPlainString());
                vars.put("refundPercent", String.valueOf(e.percent()));
                notifications.notifyEmail(NotificationType.REFUND_INITIATED, b.email(), vars, "REFUND-INIT-" + b.id());
            } else {
                notifications.notify(NotificationType.BOOKING_CANCELLED, b.id(), null);
            }
            return rid;
        });
        if (refundId != null) {
            try {
                refunds.execute(refundId);       // after commit; a failure is recorded on the refund and retried by the job
            } catch (RuntimeException ex) {
                log.error("Refund {} could not be started now; the retry job will pick it up", refundId, ex);
            }
        }
        return bookings.getForUser(reference, userId, admin);
    }

    /** Refund state of a cancelled booking, for the customer's "My bookings" page. */
    public RefundStatus refundFor(String reference, Long userId, boolean admin) {
        Row b = load(reference, userId, admin, false);
        return jdbc.query("SELECT amount, percent, status FROM refunds WHERE booking_id = ? ORDER BY id DESC LIMIT 1",
                (rs, i) -> new RefundStatus(rs.getBigDecimal(1), (Integer) rs.getObject(2), rs.getString(3)), b.id())
                .stream().findFirst().orElse(null);
    }

    private Eval evaluate(Row b, boolean admin, Integer override) {
        if (!"CONFIRMED".equals(b.status())) return denied("This booking can't be cancelled.");
        if (!(admin ? ADMIN_STAGES : CUSTOMER_STAGES).contains(b.fulfilment())) {
            return denied("This booking is already being prepared or delivered. " + CONTACT);
        }
        var policy = RefundPolicy.parse(settings.get("cancel.refund_tiers"));
        if (!admin) {
            if (!"true".equalsIgnoreCase(String.valueOf(settings.get("cancel.paid_online_enabled")).trim()) || policy.isEmpty()) {
                return denied("Paid bookings can't be cancelled online right now. " + CONTACT);
            }
            if (!b.start().isAfter(LocalDateTime.now(ZoneOffset.UTC))) return denied("The pickup time has passed. " + CONTACT);
        }
        double hours = Duration.between(LocalDateTime.now(ZoneOffset.UTC), b.start()).toMinutes() / 60.0;
        int percent = override != null ? override : policy.map(p -> p.percentFor(hours)).orElse(0);

        var pay = jdbc.query("SELECT id, amount FROM payments WHERE booking_id = ? AND status = 'CAPTURED' ORDER BY id LIMIT 1",
                (rs, i) -> new Object[]{rs.getLong(1), rs.getBigDecimal(2)}, b.id()).stream().findFirst().orElse(null);
        if (pay == null) return new Eval(true, null, 0, BigDecimal.ZERO, 0, BigDecimal.ZERO);        // nothing was collected, nothing to refund
        BigDecimal paid = (BigDecimal) pay[1];
        return new Eval(true, null, (Long) pay[0], paid, percent, RefundPolicy.refundAmount(paid, percent));
    }

    private static Eval denied(String msg) {
        return new Eval(false, msg, 0, BigDecimal.ZERO, 0, BigDecimal.ZERO);
    }

    private Row load(String reference, Long userId, boolean admin, boolean lock) {
        Row r = jdbc.query("SELECT id, user_id, status, fulfilment_status, start_at, customer_name, customer_email FROM bookings WHERE reference = ?"
                        + (lock ? " FOR UPDATE" : ""),
                (rs, i) -> new Row(rs.getLong("id"), rs.getLong("user_id"), rs.getString("status"), rs.getString("fulfilment_status"),
                        rs.getObject("start_at", LocalDateTime.class), rs.getString("customer_name"), rs.getString("customer_email")),
                reference).stream().findFirst().orElse(null);
        if (r == null || (!admin && !userId.equals(r.userId()))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found");
        }
        return r;
    }
}
