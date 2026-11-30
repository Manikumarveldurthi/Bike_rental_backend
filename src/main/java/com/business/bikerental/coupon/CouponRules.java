package com.business.bikerental.coupon;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/** Pure coupon rules (no I/O) so every rejection reason and the discount maths is unit-tested. All times UTC. */
public final class CouponRules {
    private CouponRules() {}

    public record Coupon(long id, String code, String type, BigDecimal value, BigDecimal maxDiscount, BigDecimal minSubtotal,
                         LocalDateTime startsAt, LocalDateTime endsAt, Integer usageLimit, int perUserLimit,
                         boolean firstBookingOnly, boolean active) {}

    public record Result(boolean valid, String message, BigDecimal discount) {
        static Result no(String msg) { return new Result(false, msg, BigDecimal.ZERO); }
    }

    /**
     * @param subtotal   rental + delivery (what the discount applies to; deposit and tax are never discounted)
     * @param totalUsed  redemptions still counting against the coupon's overall limit
     * @param userUsed   the same, for this customer
     * @param hasPriorBooking true if this customer already has a confirmed or completed booking
     */
    public static Result check(Coupon c, LocalDateTime now, BigDecimal subtotal, long totalUsed, long userUsed, boolean hasPriorBooking) {
        if (!c.active()) return Result.no("This coupon code is not valid.");
        if (c.startsAt() != null && now.isBefore(c.startsAt())) return Result.no("This coupon is not active yet.");
        if (c.endsAt() != null && !now.isBefore(c.endsAt())) return Result.no("This coupon has expired.");
        if (c.usageLimit() != null && totalUsed >= c.usageLimit()) return Result.no("This coupon has been fully used.");
        if (userUsed >= c.perUserLimit()) return Result.no("You have already used this coupon.");
        if (c.firstBookingOnly() && hasPriorBooking) return Result.no("This coupon is for your first booking only.");
        if (subtotal.compareTo(c.minSubtotal()) < 0) {
            return Result.no("Spend at least Rs. " + c.minSubtotal().stripTrailingZeros().toPlainString() + " on rental and delivery to use this coupon.");
        }
        return new Result(true, null, discount(c, subtotal));
    }

    /** Never negative, never more than the subtotal, PERCENT honours max_discount, rounded to paise. */
    public static BigDecimal discount(Coupon c, BigDecimal subtotal) {
        BigDecimal d = "PERCENT".equals(c.type())
                ? subtotal.multiply(c.value()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                : c.value().setScale(2, RoundingMode.HALF_UP);
        if (c.maxDiscount() != null && "PERCENT".equals(c.type())) d = d.min(c.maxDiscount());
        return d.min(subtotal).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }
}
