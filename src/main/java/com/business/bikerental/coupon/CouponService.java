package com.business.bikerental.coupon;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.coupon.CouponRules.Coupon;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Coupons never trust the browser: the client sends only a code, and the discount is worked out here, twice -
 * once for the price preview and again, under a row lock on the coupon, when the booking is created, so two customers
 * cannot both take the last redemption.
 */
@Service
public class CouponService {
    private static final Pattern CODE = Pattern.compile("^[A-Z0-9_-]{3,20}$");
    /** A redemption counts while its booking is paid/done, or unpaid but still inside its payment window. Cancelled or lapsed bookings free the coupon. */
    private static final String COUNTS = "(b.status IN ('CONFIRMED','COMPLETED') OR (b.status = 'PENDING_PAYMENT' AND b.payment_due_by > ?))";

    public record Applied(long couponId, String code, BigDecimal discount) {}
    public record Row(long id, String code, String description, String type, BigDecimal value, BigDecimal maxDiscount, BigDecimal minSubtotal,
                      Instant startsAt, Instant endsAt, Integer usageLimit, int perUserLimit, boolean firstBookingOnly, boolean active, long used) {}
    public record CreateRequest(@NotBlank @Size(max = 20) String code, @Size(max = 200) String description,
                                @NotBlank String type, @NotNull @DecimalMin("0.01") BigDecimal value, @DecimalMin("0.01") BigDecimal maxDiscount,
                                @DecimalMin("0") BigDecimal minSubtotal, LocalDate startsOn, LocalDate endsOn,
                                @Min(1) Integer usageLimit, @Min(1) @Max(100) Integer perUserLimit, Boolean firstBookingOnly) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public CouponService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /**
     * Validates a code for this customer and returns the discount. {@code lock} = true inside the booking transaction.
     * @param subtotal rental + delivery
     */
    public Applied evaluate(Long userId, String rawCode, BigDecimal subtotal, boolean lock) {
        String code = normalize(rawCode);
        if (code == null) throw invalid("This coupon code is not valid.");
        Coupon c = jdbc.query("""
                SELECT id, code, discount_type, discount_value, max_discount, min_subtotal, starts_at, ends_at, usage_limit,
                       per_user_limit, first_booking_only, active FROM coupons WHERE code = ?""" + (lock ? " FOR UPDATE" : ""),
                (rs, i) -> new Coupon(rs.getLong("id"), rs.getString("code"), rs.getString("discount_type"), rs.getBigDecimal("discount_value"),
                        rs.getBigDecimal("max_discount"), rs.getBigDecimal("min_subtotal"), rs.getObject("starts_at", LocalDateTime.class),
                        rs.getObject("ends_at", LocalDateTime.class), (Integer) rs.getObject("usage_limit"), rs.getInt("per_user_limit"),
                        rs.getBoolean("first_booking_only"), rs.getBoolean("active")), code)
                .stream().findFirst().orElseThrow(() -> invalid("This coupon code is not valid."));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        long total = jdbc.queryForObject("SELECT COUNT(*) FROM coupon_redemptions r JOIN bookings b ON b.id = r.booking_id WHERE r.coupon_id = ? AND " + COUNTS,
                Long.class, c.id(), now);
        long mine = jdbc.queryForObject("SELECT COUNT(*) FROM coupon_redemptions r JOIN bookings b ON b.id = r.booking_id WHERE r.coupon_id = ? AND r.user_id = ? AND " + COUNTS,
                Long.class, c.id(), userId, now);
        boolean prior = c.firstBookingOnly() && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT COUNT(*) > 0 FROM bookings WHERE user_id = ? AND status IN ('CONFIRMED','COMPLETED')", Boolean.class, userId));

        var result = CouponRules.check(c, now, subtotal, total, mine, prior);
        if (!result.valid()) throw invalid(result.message());
        return new Applied(c.id(), c.code(), result.discount());
    }

    /** Call in the same transaction as the booking insert, after {@link #evaluate} with lock = true. */
    public void recordRedemption(long couponId, long userId, long bookingId, BigDecimal discount) {
        jdbc.update("INSERT INTO coupon_redemptions (coupon_id, user_id, booking_id, discount_amount) VALUES (?,?,?,?)", couponId, userId, bookingId, discount);
    }

    // ---------------- owner admin ----------------

    public List<Row> list() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        return jdbc.query("""
                SELECT c.*, (SELECT COUNT(*) FROM coupon_redemptions r JOIN bookings b ON b.id = r.booking_id
                             WHERE r.coupon_id = c.id AND """ + COUNTS + """
                ) AS used FROM coupons c ORDER BY c.id DESC LIMIT 200""",
                (rs, i) -> new Row(rs.getLong("id"), rs.getString("code"), rs.getString("description"), rs.getString("discount_type"),
                        rs.getBigDecimal("discount_value"), rs.getBigDecimal("max_discount"), rs.getBigDecimal("min_subtotal"),
                        toInstant(rs.getObject("starts_at", LocalDateTime.class)), toInstant(rs.getObject("ends_at", LocalDateTime.class)),
                        (Integer) rs.getObject("usage_limit"), rs.getInt("per_user_limit"), rs.getBoolean("first_booking_only"),
                        rs.getBoolean("active"), rs.getLong("used")), now);
    }

    public void create(CreateRequest r) {
        String code = normalize(r.code());
        if (code == null) throw bad("BAD_CODE", "Code must be 3-20 letters, numbers, - or _");
        String type = r.type().toUpperCase();
        if (!type.equals("PERCENT") && !type.equals("FLAT")) throw bad("BAD_TYPE", "Type must be PERCENT or FLAT");
        if (type.equals("PERCENT") && r.value().compareTo(BigDecimal.valueOf(100)) > 0) throw bad("BAD_VALUE", "A percent coupon cannot be more than 100");
        if (r.startsOn() != null && r.endsOn() != null && r.endsOn().isBefore(r.startsOn())) throw bad("BAD_DATES", "The end date is before the start date");
        var zone = settings.zone();
        LocalDateTime from = r.startsOn() == null ? null : r.startsOn().atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime to = r.endsOn() == null ? null : r.endsOn().plusDays(1).atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();   // whole end day counts
        try {
            jdbc.update("""
                    INSERT INTO coupons (code, description, discount_type, discount_value, max_discount, min_subtotal, starts_at, ends_at,
                                         usage_limit, per_user_limit, first_booking_only, active)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,1)""",
                    code, blankToNull(r.description()), type, r.value(), type.equals("PERCENT") ? r.maxDiscount() : null,
                    r.minSubtotal() == null ? BigDecimal.ZERO : r.minSubtotal(), from, to, r.usageLimit(),
                    r.perUserLimit() == null ? 1 : r.perUserLimit(), Boolean.TRUE.equals(r.firstBookingOnly()));
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "COUPON_EXISTS", "A coupon with this code already exists");
        }
    }

    public void setActive(long id, boolean active) {
        if (jdbc.update("UPDATE coupons SET active = ? WHERE id = ?", active, id) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COUPON_NOT_FOUND", "Coupon not found");
        }
    }

    // ---------------- helpers ----------------

    /** Trim + uppercase; null when the shape is wrong (so junk never reaches a query). */
    static String normalize(String raw) {
        if (raw == null) return null;
        String c = raw.trim().toUpperCase();
        return CODE.matcher(c).matches() ? c : null;
    }

    private static Instant toInstant(LocalDateTime t) { return t == null ? null : t.toInstant(ZoneOffset.UTC); }
    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }
    private static ApiException invalid(String msg) { return new ApiException(HttpStatus.BAD_REQUEST, "COUPON_INVALID", msg); }
    private static ApiException bad(String code, String msg) { return new ApiException(HttpStatus.BAD_REQUEST, code, msg); }
}
