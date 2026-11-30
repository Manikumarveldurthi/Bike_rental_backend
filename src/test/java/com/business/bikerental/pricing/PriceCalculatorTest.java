package com.business.bikerental.pricing;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.pricing.PriceCalculator.Rules;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;

class PriceCalculatorTest {
    private static final LocalDateTime S = LocalDateTime.of(2030, 1, 1, 9, 0);
    private static final Rules NONE = new Rules(BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100"));

    private static BigDecimal d(String v) { return new BigDecimal(v); }

    @Test
    void twoExactDaysBillTwoBlocks() {
        var q = PriceCalculator.calculate(d("500"), d("2000"), S, S.plusDays(2), false, NONE);
        assertEquals(2, q.billedDays());
        assertEquals(d("1000.00"), q.rentalAmount());
        assertEquals(d("3000.00"), q.totalAmount());
    }

    @Test
    void partialBlockRoundsUp() {
        assertEquals(3, PriceCalculator.calculate(d("500"), d("0"), S, S.plusDays(2).plusMinutes(1), false, NONE).billedDays());
    }

    @Test
    void shortRentalBillsMinimumOneBlock() {
        assertEquals(1, PriceCalculator.calculate(d("500"), d("0"), S, S.plusHours(2), false, NONE).billedDays());
    }

    @Test
    void deliveryTaxAndAdvanceSplitAddUp() {
        var rules = new Rules(d("150"), d("18"), d("30"));
        var q = PriceCalculator.calculate(d("500"), d("2000"), S, S.plusDays(1), true, rules);
        assertEquals(d("117.00"), q.taxAmount());            // 18% of (500+150)
        assertEquals(d("2767.00"), q.totalAmount());         // 650 + 117 + 2000
        assertEquals(d("830.10"), q.advanceAmount());        // 30%
        assertEquals(q.totalAmount(), q.advanceAmount().add(q.balanceAmount()));
    }

    @Test
    void deliveryFeeIgnoredWhenNotRequested() {
        var q = PriceCalculator.calculate(d("500"), d("0"), S, S.plusDays(1), false, new Rules(d("150"), d("0"), d("100")));
        assertEquals(d("0.00"), q.deliveryAmount());
    }

    @Test
    void rejectsNonPositiveRange() {
        assertThrows(IllegalArgumentException.class, () -> PriceCalculator.calculate(d("1"), d("0"), S, S, false, NONE));
    }

    @Test
    void couponComesOffRentalAndDeliveryBeforeTaxAndNeverTouchesTheDeposit() {
        // 2 days x 500 = 1000, delivery 100, discount 110 -> taxable 990, 10% tax = 99, deposit 2000 untouched
        var rules = new Rules(d("100"), d("10"), d("100"));
        var q = PriceCalculator.calculate(d("500"), d("2000"), S, S.plusDays(2), true, rules, d("110"));
        assertEquals(d("110.00"), q.discountAmount());
        assertEquals(d("99.00"), q.taxAmount());
        assertEquals(d("2000.00"), q.depositAmount());
        assertEquals(d("3089.00"), q.totalAmount());          // 990 + 99 + 2000
    }

    @Test
    void discountCanNeverExceedRentalPlusDeliveryOrGoNegative() {
        var q = PriceCalculator.calculate(d("500"), d("2000"), S, S.plusDays(1), false, NONE, d("9999"));
        assertEquals(d("500.00"), q.discountAmount());
        assertEquals(d("2000.00"), q.totalAmount());           // only the deposit is left to pay
        assertEquals(d("0.00"), PriceCalculator.calculate(d("500"), d("0"), S, S.plusDays(1), false, NONE, d("-50")).discountAmount());
    }
}
