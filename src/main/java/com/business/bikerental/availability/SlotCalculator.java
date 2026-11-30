package com.business.bikerental.availability;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Interval policy: a rental [start, end) occupies hour slots from floor(start - buffer) up to ceil(end + buffer), exclusive.
 * All values are UTC. Two rentals on the same bike are compatible only if their occupied slot sets are disjoint,
 * i.e. the gap between them is at least 2 x buffer (rounded to the hour).
 */
public final class SlotCalculator {
    private SlotCalculator() {}

    public static LocalDateTime rangeStart(LocalDateTime start, int bufferMinutes) {
        return start.minusMinutes(bufferMinutes).truncatedTo(ChronoUnit.HOURS);
    }

    public static LocalDateTime rangeEnd(LocalDateTime end, int bufferMinutes) {
        LocalDateTime e = end.plusMinutes(bufferMinutes);
        LocalDateTime floor = e.truncatedTo(ChronoUnit.HOURS);
        return floor.equals(e) ? floor : floor.plusHours(1);
    }

    public static List<LocalDateTime> slots(LocalDateTime start, LocalDateTime end, int bufferMinutes) {
        List<LocalDateTime> out = new ArrayList<>();
        LocalDateTime to = rangeEnd(end, bufferMinutes);
        for (LocalDateTime s = rangeStart(start, bufferMinutes); s.isBefore(to); s = s.plusHours(1)) {
            out.add(s);
        }
        return out;
    }
}
