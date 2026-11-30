package com.business.bikerental.pricing;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.pricing.PriceCalculator.Quote;
import com.business.bikerental.pricing.PriceCalculator.Rules;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** The only place prices are decided. Clients display quotes; they never compute or submit amounts. */
@Service
public class PricingService {
    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public PricingService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    public Quote quote(Long modelId, Window w, boolean delivery) {
        return quote(modelId, w, delivery, BigDecimal.ZERO);
    }

    /** With a coupon discount already worked out by CouponService. */
    public Quote quote(Long modelId, Window w, boolean delivery, BigDecimal discount) {
        var rows = jdbc.query("SELECT price_per_day, security_deposit FROM bike_models WHERE id = ? AND active = 1",
                (rs, i) -> new BigDecimal[]{rs.getBigDecimal("price_per_day"), rs.getBigDecimal("security_deposit")}, modelId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike not found");
        Rules rules = new Rules(
                settings.getDecimal("pricing.delivery_charge", BigDecimal.ZERO),
                settings.getDecimal("pricing.tax_percent", BigDecimal.ZERO),
                settings.getDecimal("payment.advance_percent", BigDecimal.valueOf(100)));
        return PriceCalculator.calculate(rows.get(0)[0], rows.get(0)[1], w.startUtc(), w.endUtc(), delivery, rules, discount);
    }
}
