package com.business.bikerental.common;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Nightly housekeeping so hot tables stay small. Availability only ever looks at FUTURE slots, so past slot rows are
 * dead weight (without this, bike_occupancy grows forever and search slows down). Deletes run in small batches to avoid
 * long locks. Booking history itself is never touched.
 */
@Component
public class MaintenanceJob {
    private static final Logger log = LoggerFactory.getLogger(MaintenanceJob.class);
    private static final int BATCH = 5000;
    private final JdbcTemplate jdbc;

    public MaintenanceJob(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${app.maintenance.cron:0 30 3 * * *}")
    public void purge() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        int slots = loop("DELETE FROM bike_occupancy WHERE slot_start < ? LIMIT " + BATCH, now.minusDays(2));
        int holds = loop("""
                DELETE FROM booking_holds WHERE status IN ('EXPIRED','RELEASED') AND expires_at < ?
                  AND NOT EXISTS (SELECT 1 FROM bookings b WHERE b.hold_id = booking_holds.id) LIMIT""" + " " + BATCH, now.minusDays(30));
        log.info("Maintenance purge: {} past slot rows, {} dead holds removed", slots, holds);
    }

    private int loop(String sql, LocalDateTime cutoff) {
        int total = 0, n;
        do {
            n = jdbc.update(sql, cutoff);
            total += n;
        } while (n == BATCH);
        return total;
    }
}
