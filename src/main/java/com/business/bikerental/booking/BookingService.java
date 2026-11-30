package com.business.bikerental.booking;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.booking.BookingDtos.*;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.coupon.CouponService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.delivery.DeliveryAreaPolicy;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import com.business.bikerental.pricing.PriceCalculator.Quote;
import com.business.bikerental.pricing.PricingService;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Booking lifecycle: hold -> PENDING_PAYMENT booking -> CONFIRMED (after verified payment, Phase 6) | CANCELLED.
 * Slots stay reserved by the hold's occupancy rows; creating a booking extends them to the payment window,
 * and markPaid() converts them to permanent BOOKING rows.
 */
@Service
public class BookingService {
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private record HoldRow(Long id, Long bikeId, Long modelId, Long userId, LocalDateTime start, LocalDateTime end,
                           LocalDateTime expiresAt, String status) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;
    private final PricingService pricing;
    private final NotificationService notifications;
    private final DeliveryAreaPolicy deliveryArea;
    private final CouponService coupons;

    public BookingService(JdbcTemplate jdbc, BusinessSettings settings, PricingService pricing, NotificationService notifications,
                          DeliveryAreaPolicy deliveryArea, CouponService coupons) {
        this.coupons = coupons;
        this.notifications = notifications;
        this.deliveryArea = deliveryArea;
        this.jdbc = jdbc;
        this.settings = settings;
        this.pricing = pricing;
    }

    @Transactional
    public BookingView create(Long userId, String idempotencyKey, CreateBookingRequest req) {
        List<BookingView> replay = query("b.user_id = ? AND b.idempotency_key = ?", userId, idempotencyKey);
        if (!replay.isEmpty()) return replay.get(0);

        if ("true".equalsIgnoreCase(String.valueOf(settings.get("booking.require_verified_phone")).trim())
                && !Boolean.TRUE.equals(jdbc.queryForObject("SELECT phone_verified FROM users WHERE id = ?", Boolean.class, userId))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PHONE_NOT_VERIFIED", "Please verify your mobile number (My account > Your details) before booking.");
        }

        if (req.deliveryRequested() && (req.delivery() == null || req.delivery().address() == null || req.delivery().address().isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "DELIVERY_ADDRESS_REQUIRED", "A delivery address is required");
        }
        deliveryArea.check(req.deliveryRequested(),
                req.delivery() == null ? null : req.delivery().lat(), req.delivery() == null ? null : req.delivery().lng());
        HoldRow h = jdbc.query("""
                SELECT id, bike_id, model_id, user_id, start_at, end_at, expires_at, status
                FROM booking_holds WHERE id = ? FOR UPDATE""",
                (rs, i) -> new HoldRow(rs.getLong("id"), rs.getLong("bike_id"), rs.getLong("model_id"), rs.getLong("user_id"),
                        rs.getObject("start_at", LocalDateTime.class), rs.getObject("end_at", LocalDateTime.class),
                        rs.getObject("expires_at", LocalDateTime.class), rs.getString("status")),
                req.holdId()).stream().findFirst().orElse(null);
        if (h == null || !userId.equals(h.userId())) {
            throw new ApiException(HttpStatus.NOT_FOUND, "HOLD_NOT_FOUND", "Reservation not found");
        }
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (!"ACTIVE".equals(h.status()) || !h.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.CONFLICT, "HOLD_EXPIRED", "Your reservation expired. Please search again.");
        }

        Quote q = pricing.quote(h.modelId(), new Window(h.start(), h.end()), req.deliveryRequested());
        CouponService.Applied coupon = null;
        if (req.couponCode() != null && !req.couponCode().isBlank()) {
            // Re-checked here under a lock on the coupon row, whatever the price preview said a minute ago.
            coupon = coupons.evaluate(userId, req.couponCode(), q.rentalAmount().add(q.deliveryAmount()), true);
            q = pricing.quote(h.modelId(), new Window(h.start(), h.end()), req.deliveryRequested(), coupon.discount());
        }
        LocalDateTime dueBy = now.plusMinutes(settings.getInt("booking.payment_window_minutes", 20));
        jdbc.update("UPDATE booking_holds SET expires_at = ? WHERE id = ?", dueBy, h.id());
        jdbc.update("UPDATE bike_occupancy SET expires_at = ? WHERE source_type = 'HOLD' AND source_id = ?", dueBy, h.id());

        var d = req.delivery();
        boolean del = req.deliveryRequested();
        String reference = "PR" + randomCode(8);
        try {
            jdbc.update("""
                    INSERT INTO bookings (reference, user_id, bike_id, model_id, hold_id, start_at, end_at, status, fulfilment_status,
                      billed_days, rental_amount, delivery_amount, discount_amount, tax_amount, deposit_amount, total_amount,
                      advance_amount, balance_amount, customer_name, customer_phone, customer_email, delivery_requested,
                      delivery_address, delivery_lat, delivery_lng, delivery_instructions, idempotency_key, payment_due_by)
                    VALUES (?,?,?,?,?,?,?,'PENDING_PAYMENT','PENDING',?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                    reference, userId, h.bikeId(), h.modelId(), h.id(), h.start(), h.end(),
                    q.billedDays(), q.rentalAmount(), q.deliveryAmount(), q.discountAmount(), q.taxAmount(), q.depositAmount(),
                    q.totalAmount(), q.advanceAmount(), q.balanceAmount(),
                    req.fullName().trim(), req.phone(), req.email().trim().toLowerCase(), del,
                    del ? d.address() : null, del ? d.lat() : null, del ? d.lng() : null, del ? d.instructions() : null,
                    idempotencyKey, dueBy);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "BOOKING_EXISTS", "A booking already exists for this reservation");
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        if (coupon != null) coupons.recordRedemption(coupon.couponId(), userId, id, coupon.discount());
        history(id, null, "PENDING_PAYMENT", userId, "Booking created");
        return query("b.id = ?", id).get(0);
    }

    /** Called only after a server-verified payment (Phase 6). Converts the temporary reservation into a permanent one. */
    @Transactional
    public BookingView markPaid(Long bookingId, Long actorUserId) {
        var row = jdbc.query("SELECT status, hold_id, payment_due_by FROM bookings WHERE id = ? FOR UPDATE",
                (rs, i) -> new Object[]{rs.getString("status"), rs.getLong("hold_id"), rs.getObject("payment_due_by", LocalDateTime.class)},
                bookingId).stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
        if ("CONFIRMED".equals(row[0])) return query("b.id = ?", bookingId).get(0);   // idempotent
        if (!"PENDING_PAYMENT".equals(row[0])) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Booking is " + row[0]);
        }
        // If the window lapsed, the slots may already be re-sold. Payment code must refund in that case (Phase 6).
        if (!((LocalDateTime) row[2]).isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new ApiException(HttpStatus.CONFLICT, "PAYMENT_WINDOW_EXPIRED", "Payment window expired");
        }
        Long holdId = (Long) row[1];
        jdbc.update("UPDATE bike_occupancy SET source_type = 'BOOKING', source_id = ?, expires_at = NULL WHERE source_type = 'HOLD' AND source_id = ?",
                bookingId, holdId);
        jdbc.update("UPDATE booking_holds SET status = 'CONVERTED' WHERE id = ?", holdId);
        jdbc.update("UPDATE bookings SET status = 'CONFIRMED', fulfilment_status = 'CONFIRMED' WHERE id = ?", bookingId);
        history(bookingId, "PENDING_PAYMENT", "CONFIRMED", actorUserId, "Payment verified");
        notifications.notify(NotificationType.BOOKING_CONFIRMED, bookingId, null);
        notifications.notify(NotificationType.NEW_BOOKING, bookingId, null);
        notifications.notify(NotificationType.BOOKING_INVOICE, bookingId, null);    // WhatsApp invoice PDF (the email copy rides on BOOKING_CONFIRMED)
        return query("b.id = ?", bookingId).get(0);
    }

    /** Customers may cancel unpaid bookings. Cancelling paid bookings needs the owner's refund policy (pending). */
    @Transactional
    public BookingView cancelUnpaid(String reference, Long userId, boolean admin) {
        var row = jdbc.query("SELECT id, user_id, status, hold_id FROM bookings WHERE reference = ? FOR UPDATE",
                (rs, i) -> new Object[]{rs.getLong("id"), rs.getLong("user_id"), rs.getString("status"), rs.getLong("hold_id")},
                reference).stream().findFirst().orElse(null);
        if (row == null || (!admin && !userId.equals(row[1]))) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found");
        }
        if (!"PENDING_PAYMENT".equals(row[2])) {
            throw new ApiException(HttpStatus.CONFLICT, "CANCELLATION_REQUIRES_REVIEW",
                    "This booking can't be cancelled online. Please contact support.");
        }
        Long id = (Long) row[0];
        jdbc.update("DELETE FROM bike_occupancy WHERE source_type = 'HOLD' AND source_id = ?", row[3]);
        jdbc.update("UPDATE booking_holds SET status = 'RELEASED' WHERE id = ?", row[3]);
        jdbc.update("UPDATE bookings SET status = 'CANCELLED', fulfilment_status = 'CANCELLED' WHERE id = ?", id);
        history(id, "PENDING_PAYMENT", "CANCELLED", userId, "Cancelled before payment");
        notifications.notify(NotificationType.BOOKING_CANCELLED, id, null);
        return query("b.id = ?", id).get(0);
    }

    @Transactional(readOnly = true)
    public BookingView getForUser(String reference, Long userId, boolean admin) {
        return query("b.reference = ?", reference).stream()
                .filter(v -> admin || owns(v.id(), userId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
    }

    @Transactional(readOnly = true)
    public List<BookingView> listForUser(Long userId) {
        return query("b.user_id = ?", userId);
    }

    private boolean owns(long bookingId, Long userId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM bookings WHERE id = ? AND user_id = ?", Boolean.class, bookingId, userId));
    }

    private void history(long bookingId, String from, String to, Long by, String note) {
        jdbc.update("INSERT INTO booking_status_history (booking_id, from_status, to_status, changed_by, note) VALUES (?,?,?,?,?)",
                bookingId, from, to, by, note);
    }

    private List<BookingView> query(String where, Object... args) {
        return jdbc.query("""
                SELECT b.id, b.reference, b.status, b.fulfilment_status, b.model_id, b.start_at, b.end_at, b.billed_days,
                       b.rental_amount, b.delivery_amount, b.discount_amount, b.tax_amount, b.deposit_amount,
                       b.total_amount, b.advance_amount, b.balance_amount, b.payment_due_by,
                       m.name AS bike_name, b.delivery_requested, b.delivery_address
                FROM bookings b JOIN bike_models m ON m.id = b.model_id WHERE""" + " " + where + " ORDER BY b.id DESC",
                (rs, i) -> new BookingView(rs.getLong("id"), rs.getString("reference"), rs.getString("status"),
                        rs.getString("fulfilment_status"), rs.getLong("model_id"),
                        rs.getObject("start_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        rs.getObject("end_at", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        new Quote(rs.getInt("billed_days"), rs.getBigDecimal("rental_amount"), rs.getBigDecimal("delivery_amount"),
                                rs.getBigDecimal("discount_amount"), rs.getBigDecimal("tax_amount"), rs.getBigDecimal("deposit_amount"),
                                rs.getBigDecimal("total_amount"), rs.getBigDecimal("advance_amount"), rs.getBigDecimal("balance_amount")),
                        rs.getObject("payment_due_by", LocalDateTime.class).toInstant(ZoneOffset.UTC),
                        rs.getString("bike_name"), rs.getBoolean("delivery_requested"), rs.getString("delivery_address")),
                args);
    }

    private static String randomCode(int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return sb.toString();
    }
}
