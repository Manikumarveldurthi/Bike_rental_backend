package com.business.bikerental.coupon;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.coupon.CouponRules.Coupon;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

/** Pure tests (no Spring, no Docker). */
class CouponRulesTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2030, 6, 15, 12, 0);

    private static BigDecimal d(String s) { return new BigDecimal(s); }

    private static Coupon pct(String value, String max) {
        return new Coupon(1, "SAVE10", "PERCENT", d(value), max == null ? null : d(max), BigDecimal.ZERO, null, null, null, 1, false, true);
    }

    private static Coupon with(Coupon c, LocalDateTime from, LocalDateTime to, Integer limit, int perUser, boolean first, boolean active, String min) {
        return new Coupon(c.id(), c.code(), c.type(), c.value(), c.maxDiscount(), d(min), from, to, limit, perUser, first, active);
    }

    @Test
    void percentDiscountRoundsToPaiseAndRespectsTheCap() {
        assertEquals(d("100.00"), CouponRules.check(pct("10", null), NOW, d("1000"), 0, 0, false).discount());
        assertEquals(d("33.33"), CouponRules.discount(pct("10", null), d("333.33")));          // 33.333
        assertEquals(d("150.00"), CouponRules.discount(pct("50", "150"), d("1000")));           // capped
    }

    @Test
    void flatDiscountNeverExceedsTheSubtotal() {
        Coupon flat = new Coupon(2, "FLAT200", "FLAT", d("200"), null, BigDecimal.ZERO, null, null, null, 1, false, true);
        assertEquals(d("200.00"), CouponRules.discount(flat, d("1000")));
        assertEquals(d("150.00"), CouponRules.discount(flat, d("150")));                        // cannot go below zero
    }

    @Test
    void everyRejectionHasAClearReason() {
        Coupon base = pct("10", null);
        assertEquals("This coupon code is not valid.", CouponRules.check(with(base, null, null, null, 1, false, false, "0"), NOW, d("500"), 0, 0, false).message());
        assertEquals("This coupon is not active yet.", CouponRules.check(with(base, NOW.plusDays(1), null, null, 1, false, true, "0"), NOW, d("500"), 0, 0, false).message());
        assertEquals("This coupon has expired.", CouponRules.check(with(base, null, NOW.minusSeconds(1), null, 1, false, true, "0"), NOW, d("500"), 0, 0, false).message());
        assertEquals("This coupon has been fully used.", CouponRules.check(with(base, null, null, 5, 1, false, true, "0"), NOW, d("500"), 5, 0, false).message());
        assertEquals("You have already used this coupon.", CouponRules.check(base, NOW, d("500"), 0, 1, false).message());
        assertEquals("This coupon is for your first booking only.", CouponRules.check(with(base, null, null, null, 1, true, true, "0"), NOW, d("500"), 0, 0, true).message());
        assertTrue(CouponRules.check(with(base, null, null, null, 1, false, true, "800"), NOW, d("500"), 0, 0, false).message().contains("at least Rs. 800"));
    }

    @Test
    void windowEdgesAreStartInclusiveEndExclusive() {
        Coupon c = with(pct("10", null), NOW, NOW.plusDays(1), null, 1, false, true, "0");
        assertTrue(CouponRules.check(c, NOW, d("500"), 0, 0, false).valid());
        assertFalse(CouponRules.check(c, NOW.plusDays(1), d("500"), 0, 0, false).valid());
    }

    @Test
    void perUserLimitAllowsRepeatUseWhenRaised() {
        Coupon c = with(pct("10", null), null, null, null, 3, false, true, "0");
        assertTrue(CouponRules.check(c, NOW, d("500"), 10, 2, false).valid());
        assertFalse(CouponRules.check(c, NOW, d("500"), 10, 3, false).valid());
    }
}
