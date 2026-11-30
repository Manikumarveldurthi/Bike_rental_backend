package com.business.bikerental.refund;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The owner's cancellation tiers, e.g. "48:100,24:50,0:0" = 100% back if cancelled 48h or more before pickup,
 * 50% if 24h or more, otherwise 0%. Pure logic (no Spring) so it is unit-tested without a database.
 */
public final class RefundPolicy {
    public record Tier(int hoursBefore, int percent) {}

    private final List<Tier> tiers;      // highest hoursBefore first

    private RefundPolicy(List<Tier> tiers) {
        this.tiers = tiers;
    }

    /** Empty when the setting is blank or malformed: the caller then refuses online cancellation instead of guessing. */
    public static Optional<RefundPolicy> parse(String raw) {
        if (raw == null || raw.isBlank()) return Optional.empty();
        List<Tier> out = new ArrayList<>();
        try {
            for (String part : raw.split(",")) {
                String[] kv = part.trim().split(":");
                if (kv.length != 2) return Optional.empty();
                int h = Integer.parseInt(kv[0].trim()), p = Integer.parseInt(kv[1].trim());
                if (h < 0 || p < 0 || p > 100) return Optional.empty();
                out.add(new Tier(h, p));
            }
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        if (out.isEmpty()) return Optional.empty();
        out.sort(Comparator.comparingInt(Tier::hoursBefore).reversed());
        for (int i = 1; i < out.size(); i++) {
            if (out.get(i).hoursBefore() == out.get(i - 1).hoursBefore()) return Optional.empty();   // ambiguous duplicate
        }
        return Optional.of(new RefundPolicy(List.copyOf(out)));
    }

    /** Refund percent for a cancellation made {@code hoursBeforeStart} hours before pickup (fractions count). */
    public int percentFor(double hoursBeforeStart) {
        for (Tier t : tiers) {
            if (hoursBeforeStart >= t.hoursBefore()) return t.percent();
        }
        return 0;
    }

    public static BigDecimal refundAmount(BigDecimal paid, int percent) {
        return paid.multiply(BigDecimal.valueOf(percent)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    public List<Tier> tiers() { return tiers; }
}
