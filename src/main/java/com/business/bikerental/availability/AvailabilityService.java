package com.business.bikerental.availability;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class AvailabilityService {

    /** A validated rental window in UTC. */
    public record Window(LocalDateTime startUtc, LocalDateTime endUtc) {}

    public record AvailableBike(long id, String name, String brand, String category, int engineCc,
                                String transmission, BigDecimal pricePerDay, String imageUrl, long availableUnits) {}

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;

    public AvailabilityService(JdbcTemplate jdbc, BusinessSettings settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    /** Converts customer-entered business-timezone times to a validated UTC window. */
    public Window toWindow(LocalDateTime pickupLocal, LocalDateTime returnLocal) {
        var zone = settings.zone();
        LocalDateTime start = pickupLocal.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        LocalDateTime end = returnLocal.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        if (!end.isAfter(start)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RANGE", "Return must be after pickup");
        }
        if (start.isBefore(LocalDateTime.now(ZoneOffset.UTC))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PICKUP_IN_PAST", "Pickup must be in the future");
        }
        return new Window(start, end);
    }

    /**
     * Models with at least one physical bike free for the whole window (including turnaround buffers).
     * Advisory only: the authoritative check happens under row lock in HoldService.
     */
    public List<AvailableBike> search(Window w) {
        int buffer = settings.getInt("booking.buffer_minutes", 60);
        LocalDateTime from = SlotCalculator.rangeStart(w.startUtc(), buffer);
        LocalDateTime to = SlotCalculator.rangeEnd(w.endUtc(), buffer);
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        return jdbc.query("""
                SELECT m.id, m.name, m.brand, c.name AS category, m.engine_cc, m.transmission, m.price_per_day,
                       (SELECT i.url FROM bike_images i WHERE i.model_id = m.id
                         ORDER BY i.is_primary DESC, i.sort_order LIMIT 1) AS image_url,
                       COUNT(b.id) AS available_units
                FROM bike_models m
                JOIN bike_categories c ON c.id = m.category_id
                JOIN bikes b ON b.model_id = m.id AND b.status = 'ACTIVE'
                WHERE m.active = 1
                  AND NOT EXISTS (SELECT 1 FROM bike_occupancy o
                                   WHERE o.bike_id = b.id AND o.slot_start >= ? AND o.slot_start < ?
                                     AND (o.expires_at IS NULL OR o.expires_at > ?))
                GROUP BY m.id, c.name
                ORDER BY m.price_per_day, m.name
                """,
                (rs, i) -> new AvailableBike(rs.getLong("id"), rs.getString("name"), rs.getString("brand"),
                        rs.getString("category"), rs.getInt("engine_cc"), rs.getString("transmission"),
                        rs.getBigDecimal("price_per_day"), rs.getString("image_url"), rs.getLong("available_units")),
                from, to, now);
    }
}
