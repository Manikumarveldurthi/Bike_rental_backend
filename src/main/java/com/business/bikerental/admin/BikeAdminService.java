package com.business.bikerental.admin;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.availability.AvailabilityService;
import com.business.bikerental.availability.SlotCalculator;
import com.business.bikerental.common.exception.ApiException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BikeAdminService {
    public record ModelInput(Long categoryId, String name, String brand, int engineCc, String transmission, String fuelType,
                             BigDecimal mileageKmpl, String description, BigDecimal pricePerDay, BigDecimal securityDeposit, Boolean active) {}

    public record UnitRow(long id, String registrationNo, String status, long modelId, String modelName) {}

    private static final Set<String> STATUSES = Set.of("ACTIVE", "MAINTENANCE", "RETIRED");

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final AvailabilityService availability;

    public BikeAdminService(JdbcTemplate jdbc, AuditService audit, AvailabilityService availability) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.availability = availability;
    }

    @Transactional(readOnly = true)
    public List<UnitRow> units() {
        return jdbc.query("SELECT b.id, b.registration_no, b.status, m.id AS model_id, m.name FROM bikes b JOIN bike_models m ON m.id = b.model_id ORDER BY m.name, b.id LIMIT 500",
                (rs, i) -> new UnitRow(rs.getLong("id"), rs.getString("registration_no"), rs.getString("status"), rs.getLong("model_id"), rs.getString("name")));
    }

    @Transactional
    public long createModel(Long adminId, ModelInput in) {
        if (in.pricePerDay() == null || in.pricePerDay().signum() < 0) throw bad("Price must be zero or more");
        jdbc.update("""
                INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, fuel_type, mileage_kmpl, description, price_per_day, security_deposit, active)
                VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
                in.categoryId(), in.name(), in.brand(), in.engineCc(), in.transmission(), in.fuelType() == null ? "PETROL" : in.fuelType(),
                in.mileageKmpl(), in.description(), in.pricePerDay(), in.securityDeposit() == null ? BigDecimal.ZERO : in.securityDeposit(),
                in.active() == null || in.active());
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        audit.log(adminId, "MODEL_CREATED", "BIKE_MODEL", String.valueOf(id), Map.of("name", in.name()));
        return id;
    }

    @Transactional
    public void updateModel(Long adminId, long id, ModelInput in) {
        int n = jdbc.update("""
                UPDATE bike_models SET category_id = ?, name = ?, brand = ?, engine_cc = ?, transmission = ?, fuel_type = ?, mileage_kmpl = ?,
                  description = ?, price_per_day = ?, security_deposit = ?, active = ? WHERE id = ?""",
                in.categoryId(), in.name(), in.brand(), in.engineCc(), in.transmission(), in.fuelType() == null ? "PETROL" : in.fuelType(),
                in.mileageKmpl(), in.description(), in.pricePerDay(), in.securityDeposit() == null ? BigDecimal.ZERO : in.securityDeposit(),
                in.active() == null || in.active(), id);
        if (n == 0) throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike model not found");
        audit.log(adminId, "MODEL_UPDATED", "BIKE_MODEL", String.valueOf(id), Map.of("price", in.pricePerDay()));
    }

    @Transactional
    public long createUnit(Long adminId, long modelId, String registrationNo) {
        try {
            jdbc.update("INSERT INTO bikes (model_id, registration_no) VALUES (?, ?)", modelId, registrationNo.trim().toUpperCase());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "REGISTRATION_EXISTS", "That registration number already exists");
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        audit.log(adminId, "BIKE_CREATED", "BIKE", String.valueOf(id), Map.of("registration", registrationNo));
        return id;
    }

    /** Returns how many already-confirmed upcoming bookings sit on this bike so the owner can reassign them. */
    @Transactional
    public int setStatus(Long adminId, long bikeId, String status) {
        if (!STATUSES.contains(status)) throw bad("Status must be ACTIVE, MAINTENANCE or RETIRED");
        if (jdbc.update("UPDATE bikes SET status = ? WHERE id = ?", status, bikeId) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike not found");
        }
        audit.log(adminId, "BIKE_STATUS", "BIKE", String.valueOf(bikeId), Map.of("status", status));
        if ("ACTIVE".equals(status)) return 0;
        Integer affected = jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE bike_id = ? AND status = 'CONFIRMED' AND end_at > ?",
                Integer.class, bikeId, LocalDateTime.now(ZoneOffset.UTC));
        return affected == null ? 0 : affected;
    }

    /** Blocks a bike for [start, end) using the same lock + overlap-check + occupancy-PK safety as customer holds. */
    @Transactional
    public long block(Long adminId, long bikeId, LocalDateTime startLocal, LocalDateTime endLocal, String reason) {
        var w = availability.toWindow(startLocal, endLocal);
        var slots = SlotCalculator.slots(w.startUtc(), w.endUtc(), 0);
        if (jdbc.queryForList("SELECT id FROM bikes WHERE id = ? FOR UPDATE", Long.class, bikeId).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike not found");
        }
        jdbc.update("DELETE FROM bike_occupancy WHERE bike_id = ? AND expires_at IS NOT NULL AND expires_at <= ?", bikeId, LocalDateTime.now(ZoneOffset.UTC));
        boolean taken = !jdbc.queryForList("SELECT 1 FROM bike_occupancy WHERE bike_id = ? AND slot_start >= ? AND slot_start < ? LIMIT 1 FOR UPDATE",
                Integer.class, bikeId, slots.get(0), slots.get(slots.size() - 1).plusHours(1)).isEmpty();
        if (taken) throw new ApiException(HttpStatus.CONFLICT, "BIKE_BUSY", "This bike has a booking or hold in that period");
        jdbc.update("INSERT INTO bike_blocks (bike_id, start_at, end_at, reason, created_by) VALUES (?,?,?,?,?)", bikeId, w.startUtc(), w.endUtc(), reason, adminId);
        long blockId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        try {
            jdbc.batchUpdate("INSERT INTO bike_occupancy (bike_id, slot_start, source_type, source_id, expires_at) VALUES (?,?,'BLOCK',?,NULL)",
                    slots.stream().map(s -> new Object[]{bikeId, s, blockId}).toList());
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "BIKE_BUSY", "This bike has a booking or hold in that period");
        }
        audit.log(adminId, "BIKE_BLOCKED", "BIKE", String.valueOf(bikeId), Map.of("blockId", blockId, "reason", reason == null ? "" : reason));
        return blockId;
    }

    @Transactional
    public void unblock(Long adminId, long blockId) {
        jdbc.update("DELETE FROM bike_occupancy WHERE source_type = 'BLOCK' AND source_id = ?", blockId);
        if (jdbc.update("DELETE FROM bike_blocks WHERE id = ?", blockId) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BLOCK_NOT_FOUND", "Block not found");
        }
        audit.log(adminId, "BIKE_UNBLOCKED", "BIKE_BLOCK", String.valueOf(blockId), null);
    }

    private static ApiException bad(String m) { return new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", m); }
}
