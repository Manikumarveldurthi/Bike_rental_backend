package com.business.bikerental.booking;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Releases expired holds. Correctness never depends on this job (readers/writers ignore expired rows); it is housekeeping. */
@Component
public class HoldExpiryJob {
    private final JdbcTemplate jdbc;

    public HoldExpiryJob(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${app.holds.sweep-ms:60000}")
    @Transactional
    public void sweep() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("DELETE FROM bike_occupancy WHERE source_type = 'HOLD' AND expires_at <= ?", now);
        jdbc.update("UPDATE booking_holds SET status = 'EXPIRED' WHERE status = 'ACTIVE' AND expires_at <= ?", now);
    }
}
