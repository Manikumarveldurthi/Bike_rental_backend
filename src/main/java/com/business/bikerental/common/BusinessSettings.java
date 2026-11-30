package com.business.bikerental.common;

import java.math.BigDecimal;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Reads owner-configurable values from business_settings (never hardcode policy in code). */
@Component
public class BusinessSettings {
    private final JdbcTemplate jdbc;

    public BusinessSettings(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String get(String key) {
        var r = jdbc.queryForList("SELECT setting_value FROM business_settings WHERE setting_key = ?", String.class, key);
        return r.isEmpty() ? null : r.get(0);
    }

    /** Blank or non-numeric => fallback (an owner who clears a field must never turn bookings into HTTP 500s). */
    public int getInt(String key, int fallback) {
        String v = get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Comma separated integers, e.g. "24,2". Invalid or missing => fallback. */
    public List<Integer> getIntList(String key, List<Integer> fallback) {
        String v = get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return Arrays.stream(v.split(",")).map(String::trim).filter(x -> !x.isEmpty()).map(Integer::parseInt).toList();
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** Blank or non-numeric => fallback, same reasoning as getInt. */
    public BigDecimal getDecimal(String key, BigDecimal fallback) {
        String v = get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return new BigDecimal(v.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public ZoneId zone() {
        String z = get("business.timezone");
        return ZoneId.of(z == null ? "Asia/Kolkata" : z);
    }
}
