package com.business.bikerental.payment;

import com.business.bikerental.booking.BookingService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import com.business.bikerental.payment.PaymentDtos.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Money rules: (1) amounts are computed from the booking row, never from the client; (2) a payment only counts after
 * HMAC verification (checkout callback or webhook); (3) settlement is idempotent, so retries, double clicks and
 * webhook+callback races cannot confirm twice; (4) a payment that lands after the slot was released is flagged
 * REFUND_REQUIRED instead of silently confirming a booking that may now be double-sold.
 */
@Service
public class PaymentService {
    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private record BookingRow(Long id, String status, BigDecimal advance, LocalDateTime dueBy) {}

    private final JdbcTemplate jdbc;
    private final RazorpayClient razorpay;
    private final RazorpayProperties props;
    private final BookingService bookings;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;
    private final NotificationService notifications;

    public PaymentService(JdbcTemplate jdbc, RazorpayClient razorpay, RazorpayProperties props, BookingService bookings,
                          ObjectMapper mapper, PlatformTransactionManager txManager, NotificationService notifications) {
        this.notifications = notifications;
        this.jdbc = jdbc;
        this.razorpay = razorpay;
        this.props = props;
        this.bookings = bookings;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(txManager);
    }

    public CreateOrderResponse createOrder(Long userId, String reference) {
        requireConfigured();
        return tx.execute(st -> {
            BookingRow b = jdbc.query("SELECT id, status, advance_amount, payment_due_by FROM bookings WHERE reference = ? AND user_id = ? FOR UPDATE",
                    (rs, i) -> new BookingRow(rs.getLong("id"), rs.getString("status"), rs.getBigDecimal("advance_amount"),
                            rs.getObject("payment_due_by", LocalDateTime.class)), reference, userId)
                    .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
            if (!"PENDING_PAYMENT".equals(b.status())) {
                throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", "This booking is not awaiting payment");
            }
            if (!b.dueBy().isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
                throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_WINDOW_EXPIRED", "Payment window expired. Please book again.");
            }
            if (b.advance().signum() <= 0) {
                throw new ApiException(HttpStatus.CONFLICT, "NOTHING_TO_PAY", "No online payment is due for this booking");
            }
            long paise = b.advance().movePointRight(2).longValueExact();
            // Booking row is locked FOR UPDATE, so concurrent clicks reuse one gateway order.
            var existing = jdbc.queryForList("SELECT razorpay_order_id FROM payments WHERE booking_id = ? AND status = 'CREATED' ORDER BY id DESC LIMIT 1",
                    String.class, b.id());
            String orderId = existing.isEmpty() ? razorpay.createOrder(paise, "INR", reference) : existing.get(0);
            if (existing.isEmpty()) {
                jdbc.update("INSERT INTO payments (booking_id, razorpay_order_id, amount, currency, status) VALUES (?,?,?,'INR','CREATED')",
                        b.id(), orderId, b.advance());
            }
            return new CreateOrderResponse(orderId, paise, "INR", props.keyId(), reference);
        });
    }

    /** Checkout callback. The browser's success message alone proves nothing; only the signature does. */
    public void verify(Long userId, VerifyRequest req) {
        requireConfigured();
        if (!RazorpaySignature.verifyPayment(req.orderId(), req.paymentId(), req.signature(), props.keySecret())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SIGNATURE", "Payment could not be verified");
        }
        Integer owned = jdbc.queryForObject("SELECT COUNT(*) FROM payments p JOIN bookings b ON b.id = p.booking_id WHERE p.razorpay_order_id = ? AND b.user_id = ?",
                Integer.class, req.orderId(), userId);
        if (owned == null || owned == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found");
        }
        settle(req.orderId(), req.paymentId());
    }

    /** @return true if the request was authentic (even if the event was irrelevant), so the gateway stops retrying. */
    public boolean handleWebhook(String rawBody, String signature, String eventId) {
        if (!RazorpaySignature.verifyWebhook(rawBody, signature, props.webhookSecret())) {
            return false;
        }
        try {
            JsonNode root = mapper.readTree(rawBody);
            String type = root.path("event").asText();
            JsonNode payment = root.path("payload").path("payment").path("entity");
            String orderId = payment.path("order_id").asText(null);
            String paymentId = payment.path("id").asText(null);
            if (orderId != null && paymentId != null) {
                try {
                    if ("payment.captured".equals(type) || "order.paid".equals(type)) {
                        settle(orderId, paymentId);
                    } else if ("payment.failed".equals(type)) {
                        int failed = jdbc.update("UPDATE payments SET status = 'FAILED' WHERE razorpay_order_id = ? AND status = 'CREATED'", orderId);
                        if (failed > 0) {
                            Long bid = jdbc.queryForObject("SELECT booking_id FROM payments WHERE razorpay_order_id = ?", Long.class, orderId);
                            tx.executeWithoutResult(st -> notifications.notify(NotificationType.PAYMENT_FAILED_OWNER, bid, orderId));
                        }
                    }
                } catch (ApiException e) {
                    if (e.getStatus() != HttpStatus.NOT_FOUND) throw e;
                    log.warn("Webhook for unknown order {}", orderId);
                }
            }
            if (eventId != null) {
                try {
                    jdbc.update("INSERT INTO payment_events (event_id, event_type) VALUES (?, ?)", eventId, type);
                } catch (DuplicateKeyException ignored) { /* duplicate delivery: already processed */ }
            }
            return true;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_WEBHOOK", "Unreadable webhook payload");
        }
    }

    public List<PaymentView> history(Long userId) {
        return jdbc.query("""
                SELECT p.id, b.reference, p.amount, p.status, p.created_at FROM payments p
                JOIN bookings b ON b.id = p.booking_id WHERE b.user_id = ? ORDER BY p.id DESC LIMIT 100""",
                (rs, i) -> new PaymentView(rs.getLong("id"), rs.getString("reference"), rs.getBigDecimal("amount"), rs.getString("status"),
                        rs.getObject("created_at", LocalDateTime.class).toInstant(ZoneOffset.UTC)), userId);
    }

    /** Idempotent: safe to call from checkout callback and webhook in any order, any number of times. */
    void settle(String orderId, String paymentId) {
        Long bookingId = tx.execute(st -> {
            var row = jdbc.query("SELECT id, booking_id, status FROM payments WHERE razorpay_order_id = ? FOR UPDATE",
                    (rs, i) -> new Object[]{rs.getLong("id"), rs.getLong("booking_id"), rs.getString("status")}, orderId)
                    .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PAYMENT_NOT_FOUND", "Payment not found"));
            String status = (String) row[2];
            if ("REFUND_REQUIRED".equals(status) || "REFUNDED".equals(status)) return null;
            if ("CREATED".equals(status) || "FAILED".equals(status)) {
                jdbc.update("UPDATE payments SET status = 'CAPTURED', razorpay_payment_id = ?, captured_at = ? WHERE id = ?",
                        paymentId, LocalDateTime.now(ZoneOffset.UTC), row[0]);
            }
            return (Long) row[1];
        });
        if (bookingId == null) return;
        try {
            bookings.markPaid(bookingId, null);     // idempotent; own transaction
        } catch (ApiException e) {
            if ("PAYMENT_WINDOW_EXPIRED".equals(e.getCode()) || "INVALID_STATE".equals(e.getCode())) {
                tx.executeWithoutResult(st -> {
                    jdbc.update("UPDATE payments SET status = 'REFUND_REQUIRED' WHERE razorpay_order_id = ?", orderId);
                    notifications.notify(NotificationType.REFUND_REQUIRED_OWNER, bookingId, orderId);
                });
                log.error("Payment {} captured but booking {} could not be confirmed ({}). Refund required.", paymentId, bookingId, e.getCode());
                throw new ApiException(HttpStatus.CONFLICT, "REFUND_REQUIRED",
                        "Your payment arrived after the reservation expired. It will be refunded.");
            }
            throw e;
        }
    }

    private void requireConfigured() {
        if (!props.configured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PAYMENTS_NOT_CONFIGURED", "Online payments are not available yet");
        }
    }
}
