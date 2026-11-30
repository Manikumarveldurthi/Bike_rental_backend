package com.business.bikerental.refund;

import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import com.business.bikerental.payment.RazorpayClient;
import com.business.bikerental.payment.RazorpayProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Money going OUT. Rules:
 * (1) the refund row is written in the same transaction as the cancellation, so a cancelled paid booking can never
 *     exist without its refund record;
 * (2) the gateway is called OUTSIDE any database transaction (a slow API must not hold row locks);
 * (3) one refund per payment (unique key), and every gateway call carries our own receipt ("RF<id>"), which is searched
 *     first on a retry, so a timeout followed by a retry can never refund twice;
 * (4) a failed refund is never lost: it stays FAILED, the owner is told, and it can be retried from Admin -> Refunds.
 */
@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);

    public record RefundRow(long id, String reference, String customerName, BigDecimal amount, Integer percent, String status,
                            int attempts, String lastError, String reason, Instant createdAt) {}
    public record NeedsRefund(long paymentId, String reference, String customerName, BigDecimal amount) {}
    public record Overview(List<RefundRow> refunds, List<NeedsRefund> needsRefund) {}

    private record Claim(long id, Long bookingId, long paymentId, String rzpPaymentId, BigDecimal amount, int priorAttempts) {}

    private final JdbcTemplate jdbc;
    private final RazorpayClient razorpay;
    private final RazorpayProperties props;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public RefundService(JdbcTemplate jdbc, RazorpayClient razorpay, RazorpayProperties props,
                         NotificationService notifications, PlatformTransactionManager txManager) {
        this.jdbc = jdbc;
        this.razorpay = razorpay;
        this.props = props;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Inserts a REQUESTED refund. Must run inside the caller's transaction. */
    public long create(long paymentId, long bookingId, BigDecimal amount, int percent, String reason, Long by) {
        KeyHolder kh = new GeneratedKeyHolder();
        try {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO refunds (payment_id, booking_id, amount, percent, status, reason, created_by) VALUES (?,?,?,?, 'REQUESTED', ?, ?)",
                        Statement.RETURN_GENERATED_KEYS);
                ps.setLong(1, paymentId);
                ps.setLong(2, bookingId);
                ps.setBigDecimal(3, amount);
                ps.setInt(4, percent);
                ps.setString(5, reason);
                if (by == null) ps.setNull(6, java.sql.Types.BIGINT); else ps.setLong(6, by);
                return ps;
            }, kh);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REFUNDED", "This payment already has a refund");
        }
        return kh.getKey().longValue();
    }

    /**
     * Sends the refund to Razorpay. Safe to call repeatedly and from several places (cancel, retry button, scheduled job):
     * a refund that is PROCESSED is skipped, and one currently PROCESSING is left alone for 10 minutes.
     * Gateway problems are recorded on the row and never thrown, because the booking is already cancelled.
     */
    public void execute(long refundId) {
        Claim c = tx.execute(st -> {
            var rows = jdbc.query("""
                    SELECT r.id, r.booking_id, r.amount, r.attempts, r.status, p.id AS pid, p.razorpay_payment_id,
                           TIMESTAMPDIFF(MINUTE, r.updated_at, NOW(6)) AS idle_min
                    FROM refunds r JOIN payments p ON p.id = r.payment_id WHERE r.id = ? FOR UPDATE""",
                    (rs, i) -> new Object[]{rs.getLong("id"), (Long) rs.getObject("booking_id"), rs.getBigDecimal("amount"), rs.getInt("attempts"),
                            rs.getString("status"), rs.getLong("pid"), rs.getString("razorpay_payment_id"), rs.getLong("idle_min")}, refundId);
            if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "REFUND_NOT_FOUND", "Refund not found");
            Object[] r = rows.get(0);
            String status = (String) r[4];
            if ("PROCESSED".equals(status)) return null;
            if ("PROCESSING".equals(status) && (long) r[7] < 10) return null;      // another worker is on it
            jdbc.update("UPDATE refunds SET status = 'PROCESSING', attempts = attempts + 1, last_error = NULL WHERE id = ?", refundId);
            return new Claim(refundId, (Long) r[1], (long) r[5], (String) r[6], (BigDecimal) r[2], (int) r[3]);
        });
        if (c == null) return;

        String receipt = "RF" + c.id();
        try {
            if (!props.configured()) throw new IllegalStateException("Razorpay is not configured on this server");
            if (c.rzpPaymentId() == null || c.rzpPaymentId().isBlank()) throw new IllegalStateException("The payment has no Razorpay payment id");
            String gatewayId = c.priorAttempts() > 0 ? razorpay.findRefundIdByReceipt(c.rzpPaymentId(), receipt) : null;
            if (gatewayId == null) {
                long paise = c.amount().movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
                gatewayId = razorpay.createRefund(c.rzpPaymentId(), paise, receipt);
            }
            String done = gatewayId;
            tx.executeWithoutResult(st -> {
                jdbc.update("UPDATE refunds SET status = 'PROCESSED', razorpay_refund_id = ?, last_error = NULL WHERE id = ?", done, c.id());
                jdbc.update("UPDATE payments SET status = 'REFUNDED' WHERE id = ? AND amount <= ?", c.paymentId(), c.amount());   // partial refunds stay CAPTURED
            });
            log.info("Refund {} processed ({})", c.id(), done);
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            String shortMsg = msg.length() > 480 ? msg.substring(0, 480) : msg;
            log.error("Refund {} failed: {}", c.id(), shortMsg);
            tx.executeWithoutResult(st -> {
                jdbc.update("UPDATE refunds SET status = 'FAILED', last_error = ? WHERE id = ?", shortMsg, c.id());
                if (c.bookingId() != null) {
                    notifications.notify(NotificationType.REFUND_FAILED_OWNER, c.bookingId(), "R" + c.id() + "A" + (c.priorAttempts() + 1));
                }
            });
        }
    }

    /** Admin "Retry" button. */
    public RefundRow retry(long refundId) {
        String status = jdbc.query("SELECT status FROM refunds WHERE id = ?", (rs, i) -> rs.getString(1), refundId)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "REFUND_NOT_FOUND", "Refund not found"));
        if ("PROCESSED".equals(status)) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REFUNDED", "This refund was already sent");
        execute(refundId);
        return list().refunds().stream().filter(r -> r.id() == refundId).findFirst().orElseThrow();
    }

    /** A payment that arrived after the reservation expired (REFUND_REQUIRED): refund it in full. */
    public RefundRow refundRequiredPayment(long paymentId, Long adminId) {
        Long refundId = tx.execute(st -> {
            var rows = jdbc.query("SELECT status, amount, booking_id FROM payments WHERE id = ? FOR UPDATE",
                    (rs, i) -> new Object[]{rs.getString(1), rs.getBigDecimal(2), rs.getLong(3)}, paymentId);
            if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found");
            if (!"REFUND_REQUIRED".equals(rows.get(0)[0])) {
                throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", "This payment is not waiting for a refund");
            }
            return create(paymentId, (Long) rows.get(0)[2], (BigDecimal) rows.get(0)[1], 100, "Payment arrived after the reservation expired", adminId);
        });
        execute(refundId);
        return list().refunds().stream().filter(r -> r.id() == refundId).findFirst().orElseThrow();
    }

    public Overview list() {
        List<RefundRow> refunds = jdbc.query("""
                SELECT r.id, b.reference, b.customer_name, r.amount, r.percent, r.status, r.attempts, r.last_error, r.reason, r.created_at
                FROM refunds r LEFT JOIN bookings b ON b.id = r.booking_id ORDER BY r.id DESC LIMIT 200""",
                (rs, i) -> new RefundRow(rs.getLong("id"), rs.getString("reference"), rs.getString("customer_name"), rs.getBigDecimal("amount"),
                        (Integer) rs.getObject("percent"), rs.getString("status"), rs.getInt("attempts"), rs.getString("last_error"),
                        rs.getString("reason"), rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)));
        List<NeedsRefund> needs = jdbc.query("""
                SELECT p.id, b.reference, b.customer_name, p.amount FROM payments p JOIN bookings b ON b.id = p.booking_id
                WHERE p.status = 'REFUND_REQUIRED' AND NOT EXISTS (SELECT 1 FROM refunds r WHERE r.payment_id = p.id)
                ORDER BY p.id DESC""",
                (rs, i) -> new NeedsRefund(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4)));
        return new Overview(refunds, needs);
    }

    /** Ids the scheduled job should (re)try: never sent, failed with attempts left, or stuck PROCESSING (crash mid-call). */
    public List<Long> retryable() {
        return jdbc.queryForList("""
                SELECT id FROM refunds
                WHERE (status IN ('REQUESTED','FAILED') AND attempts < 5 AND updated_at < NOW(6) - INTERVAL 5 MINUTE)
                   OR (status = 'PROCESSING' AND updated_at < NOW(6) - INTERVAL 10 MINUTE)
                ORDER BY id LIMIT 50""", Long.class);
    }
}
