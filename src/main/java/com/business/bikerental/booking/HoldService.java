package com.business.bikerental.booking;

import com.business.bikerental.availability.AvailabilityService.Window;
import com.business.bikerental.availability.SlotCalculator;
import com.business.bikerental.booking.HoldDtos.HoldResponse;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates temporary reservations. Concurrency strategy (per physical bike):
 *  1. SELECT ... FOR UPDATE on the bike row serialises competing writers.
 *  2. Overlap check uses a LOCKING read (FOR UPDATE): a plain read would use the transaction's old snapshot and
 *     miss a competitor that committed while we waited for the lock (REPEATABLE READ).
 *  3. bike_occupancy PRIMARY KEY (bike_id, slot_start) rejects any overlap that slips through (defence in depth).
 * Bikes are always locked in ascending id order, one at a time, so waiters cannot deadlock each other.
 */
@Service
public class HoldService {
    private static final int MAX_OPEN_HOLDS_PER_USER = 3;

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public HoldService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Transactional
    public HoldResponse createHold(Long userId, String idempotencyKey, Long modelId, Window w) {
        List<HoldResponse> replay = jdbc.query(
                "SELECT id, model_id, start_at, end_at, expires_at FROM booking_holds WHERE user_id = ? AND idempotency_key = ?",
                (rs, i) -> toResponse(rs.getLong("id"), rs.getLong("model_id"), rs.getObject("start_at", LocalDateTime.class),
                        rs.getObject("end_at", LocalDateTime.class), rs.getObject("expires_at", LocalDateTime.class)),
                userId, idempotencyKey);
        if (!replay.isEmpty()) {
            return replay.get(0);   // idempotent replay: same key => same hold, never a second reservation
        }

        int buffer = settings.getInt("booking.buffer_minutes", 60);
        int ttl = settings.getInt("booking.hold_ttl_minutes", 15);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        // Anti-hoarding: one account cannot block the whole fleet with unpaid reservations.
        Integer open = jdbc.queryForObject(
                "SELECT COUNT(*) FROM booking_holds WHERE user_id = ? AND status = 'ACTIVE' AND expires_at > ?",
                Integer.class, userId, now);
        if (open != null && open >= MAX_OPEN_HOLDS_PER_USER) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_HOLDS",
                    "You already have several unpaid reservations. Please pay for or cancel them first.");
        }
        LocalDateTime expires = now.plusMinutes(ttl);
        LocalDateTime from = SlotCalculator.rangeStart(w.startUtc(), buffer);
        LocalDateTime to = SlotCalculator.rangeEnd(w.endUtc(), buffer);

        List<Long> bikeIds = jdbc.queryForList(
                "SELECT id FROM bikes WHERE model_id = ? AND status = 'ACTIVE' ORDER BY id", Long.class, modelId);
        if (bikeIds.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "This bike is not available for rent");
        }

        try {
            for (Long bikeId : bikeIds) {
                List<String> status = jdbc.queryForList("SELECT status FROM bikes WHERE id = ? FOR UPDATE", String.class, bikeId);
                if (status.isEmpty() || !"ACTIVE".equals(status.get(0))) continue;   // re-check under lock

                jdbc.update("DELETE FROM bike_occupancy WHERE bike_id = ? AND expires_at IS NOT NULL AND expires_at <= ?", bikeId, now);
                boolean taken = !jdbc.queryForList(
                        "SELECT 1 FROM bike_occupancy WHERE bike_id = ? AND slot_start >= ? AND slot_start < ? LIMIT 1 FOR UPDATE",
                        Integer.class, bikeId, from, to).isEmpty();
                if (taken) continue;

                jdbc.update("""
                        INSERT INTO booking_holds (bike_id, model_id, user_id, start_at, end_at, expires_at, status, idempotency_key)
                        VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?)""",
                        bikeId, modelId, userId, w.startUtc(), w.endUtc(), expires, idempotencyKey);
                Long holdId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);

                List<Object[]> rows = SlotCalculator.slots(w.startUtc(), w.endUtc(), buffer).stream()
                        .map(s -> new Object[]{bikeId, s, "HOLD", holdId, expires}).toList();
                jdbc.batchUpdate("INSERT INTO bike_occupancy (bike_id, slot_start, source_type, source_id, expires_at) VALUES (?,?,?,?,?)", rows);
                return toResponse(holdId, modelId, w.startUtc(), w.endUtc(), expires);
            }
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "SLOT_UNAVAILABLE", "Those dates were just taken. Please pick another slot.");
        }
        throw new ApiException(HttpStatus.CONFLICT, "NO_BIKE_AVAILABLE", "No bike of this model is free for those dates");
    }

    private static HoldResponse toResponse(Long id, Long modelId, LocalDateTime start, LocalDateTime end, LocalDateTime expires) {
        return new HoldResponse(id, modelId, start.toInstant(ZoneOffset.UTC), end.toInstant(ZoneOffset.UTC), expires.toInstant(ZoneOffset.UTC));
    }
}
