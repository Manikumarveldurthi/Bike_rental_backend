package com.business.bikerental.finance;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** A report period given as whole LOCAL dates (inclusive), converted to a half-open UTC interval for the database. */
public record DateRange(LocalDate from, LocalDate to, LocalDateTime startUtc, LocalDateTime endUtcExclusive) {
    public static final int MAX_DAYS = 366;

    public static DateRange of(LocalDate from, LocalDate to, ZoneId zone) {
        if (from == null || to == null) throw new IllegalArgumentException("Choose a start and end date");
        if (to.isBefore(from)) throw new IllegalArgumentException("The end date is before the start date");
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) throw new IllegalArgumentException("Choose a period of at most " + MAX_DAYS + " days");
        LocalDateTime start = from.atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime end = to.plusDays(1).atStartOfDay(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        return new DateRange(from, to, start, end);
    }
}
