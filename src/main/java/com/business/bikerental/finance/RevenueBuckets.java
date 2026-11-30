package com.business.bikerental.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Groups payments into business-timezone days (a 11:30 PM IST payment belongs to that IST day, not the next UTC day). */
public final class RevenueBuckets {
    public record Payment(LocalDateTime capturedAtUtc, BigDecimal amount) {}

    public record Day(LocalDate date, BigDecimal amount, int payments) {}

    private RevenueBuckets() {}

    /** Every day from..to inclusive appears, including days with no revenue (so charts have no gaps). */
    public static List<Day> byDay(List<Payment> payments, ZoneId zone, LocalDate from, LocalDate to) {
        Map<LocalDate, BigDecimal> sums = new TreeMap<>();
        Map<LocalDate, Integer> counts = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) { sums.put(d, BigDecimal.ZERO); counts.put(d, 0); }
        for (Payment p : payments) {
            LocalDate d = p.capturedAtUtc().atZone(ZoneOffset.UTC).withZoneSameInstant(zone).toLocalDate();
            if (!sums.containsKey(d)) continue;
            sums.merge(d, p.amount(), BigDecimal::add);
            counts.merge(d, 1, Integer::sum);
        }
        List<Day> out = new ArrayList<>();
        sums.forEach((d, amt) -> out.add(new Day(d, amt.setScale(2), counts.get(d))));
        return out;
    }
}
