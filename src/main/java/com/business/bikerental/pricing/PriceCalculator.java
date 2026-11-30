package com.business.bikerental.pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Pure pricing maths (no I/O) so it is exhaustively testable. Billing model (owner-confirmable): rolling 24-hour
 * blocks counted from pickup, partial blocks round up, minimum one block. Coupons/discounts plug in later via discount.
 */
public final class PriceCalculator {
    private PriceCalculator() {}

    public record Rules(BigDecimal deliveryCharge, BigDecimal taxPercent, BigDecimal advancePercent) {}

    public record Quote(int billedDays, BigDecimal rentalAmount, BigDecimal deliveryAmount, BigDecimal discountAmount,
                        BigDecimal taxAmount, BigDecimal depositAmount, BigDecimal totalAmount,
                        BigDecimal advanceAmount, BigDecimal balanceAmount) {}

    public static Quote calculate(BigDecimal pricePerDay, BigDecimal deposit, LocalDateTime start, LocalDateTime end,
                                  boolean delivery, Rules rules) {
        return calculate(pricePerDay, deposit, start, end, delivery, rules, BigDecimal.ZERO);
    }

    /** {@code discountIn} (a coupon) comes off rental + delivery only, never the deposit, and can never exceed that amount. Tax is charged on what remains. */
    public static Quote calculate(BigDecimal pricePerDay, BigDecimal deposit, LocalDateTime start, LocalDateTime end,
                                  boolean delivery, Rules rules, BigDecimal discountIn) {
        long minutes = Duration.between(start, end).toMinutes();
        if (minutes <= 0) throw new IllegalArgumentException("end must be after start");
        int days = (int) Math.max(1, (minutes + 1439) / 1440);

        BigDecimal rental = money(pricePerDay.multiply(BigDecimal.valueOf(days)));
        BigDecimal deliveryAmt = delivery ? money(rules.deliveryCharge()) : money(BigDecimal.ZERO);
        BigDecimal discount = money(discountIn.max(BigDecimal.ZERO).min(rental.add(deliveryAmt)));
        BigDecimal taxable = rental.add(deliveryAmt).subtract(discount);
        BigDecimal tax = money(taxable.multiply(rules.taxPercent()).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
        BigDecimal dep = money(deposit);
        BigDecimal total = taxable.add(tax).add(dep);
        BigDecimal advance = money(total.multiply(rules.advancePercent()).divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
        return new Quote(days, rental, deliveryAmt, discount, tax, dep, total, advance, total.subtract(advance));
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
