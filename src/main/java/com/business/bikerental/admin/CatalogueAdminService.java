package com.business.bikerental.admin;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.storage.ImageStorage;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Owner-side catalogue: categories, model list with photos, photo upload/delete/main-photo. */
@Service
public class CatalogueAdminService {
    public record ImageRow(long id, String url, boolean primary) {}

    public record ModelRow(long id, long categoryId, String category, String name, String brand, int engineCc, String transmission,
                           String fuelType, BigDecimal mileageKmpl, String description, BigDecimal pricePerDay,
                           BigDecimal securityDeposit, boolean active, long units, List<ImageRow> images) {}

    static final int MAX_IMAGES_PER_MODEL = 8;

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ImageStorage storage;

    public CatalogueAdminService(JdbcTemplate jdbc, AuditService audit, ImageStorage storage) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.storage = storage;
    }

    /** Two queries total (models, then all their images), never one per model. */
    @Transactional(readOnly = true)
    public List<ModelRow> models() {
        Map<Long, ModelRow> byId = new HashMap<>();
        List<ModelRow> rows = jdbc.query("""
                SELECT m.id, m.category_id, c.name AS category, m.name, m.brand, m.engine_cc, m.transmission, m.fuel_type, m.mileage_kmpl,
                       m.description, m.price_per_day, m.security_deposit, m.active,
                       (SELECT COUNT(*) FROM bikes b WHERE b.model_id = m.id) AS units
                FROM bike_models m JOIN bike_categories c ON c.id = m.category_id ORDER BY m.name LIMIT 500""",
                (rs, i) -> new ModelRow(rs.getLong("id"), rs.getLong("category_id"), rs.getString("category"), rs.getString("name"),
                        rs.getString("brand"), rs.getInt("engine_cc"), rs.getString("transmission"), rs.getString("fuel_type"),
                        rs.getBigDecimal("mileage_kmpl"), rs.getString("description"), rs.getBigDecimal("price_per_day"),
                        rs.getBigDecimal("security_deposit"), rs.getBoolean("active"), rs.getLong("units"), new ArrayList<>()));
        rows.forEach(r -> byId.put(r.id(), r));
        jdbc.query("SELECT id, model_id, url, is_primary FROM bike_images ORDER BY model_id, is_primary DESC, sort_order, id", rs -> {
            ModelRow m = byId.get(rs.getLong("model_id"));
            if (m != null) m.images().add(new ImageRow(rs.getLong("id"), rs.getString("url"), rs.getBoolean("is_primary")));
        });
        return rows;
    }

    @Transactional
    public long createCategory(Long adminId, String name) {
        String clean = name.trim();
        String slug = clean.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Enter a category name");
        try {
            jdbc.update("INSERT INTO bike_categories (name, slug) VALUES (?, ?)", clean, slug);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "CATEGORY_EXISTS", "That category already exists");
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        audit.log(adminId, "CATEGORY_CREATED", "BIKE_CATEGORY", String.valueOf(id), Map.of("name", clean));
        return id;
    }

    @Transactional
    public ImageRow addImage(Long adminId, long modelId, MultipartFile file) {
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM bike_models WHERE id = ?", Integer.class, modelId);
        if (exists == null || exists == 0) throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike model not found");
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM bike_images WHERE model_id = ?", Integer.class, modelId);
        int existing = count == null ? 0 : count;
        if (existing >= MAX_IMAGES_PER_MODEL) {
            throw new ApiException(HttpStatus.CONFLICT, "TOO_MANY_IMAGES", "A bike can have at most " + MAX_IMAGES_PER_MODEL + " photos");
        }
        String url = storage.save(file);
        try {
            jdbc.update("INSERT INTO bike_images (model_id, url, sort_order, is_primary) VALUES (?,?,?,?)", modelId, url, existing, existing == 0);
        } catch (RuntimeException e) {
            storage.delete(url);              // never leave an orphan file behind a failed insert
            throw e;
        }
        long id = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        audit.log(adminId, "IMAGE_ADDED", "BIKE_MODEL", String.valueOf(modelId), Map.of("imageId", id));
        return new ImageRow(id, url, existing == 0);
    }

    @Transactional
    public void deleteImage(Long adminId, long imageId) {
        var row = jdbc.query("SELECT model_id, url, is_primary FROM bike_images WHERE id = ?",
                (rs, i) -> new Object[]{rs.getLong("model_id"), rs.getString("url"), rs.getBoolean("is_primary")}, imageId)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Photo not found"));
        jdbc.update("DELETE FROM bike_images WHERE id = ?", imageId);
        storage.delete((String) row[1]);
        if ((Boolean) row[2]) {       // the main photo was removed: promote the next one so listings never lose their picture
            jdbc.update("UPDATE bike_images SET is_primary = 1 WHERE model_id = ? ORDER BY sort_order, id LIMIT 1", row[0]);
        }
        audit.log(adminId, "IMAGE_DELETED", "BIKE_MODEL", String.valueOf(row[0]), Map.of("imageId", imageId));
    }

    @Transactional
    public void setPrimary(Long adminId, long imageId) {
        Long modelId = jdbc.query("SELECT model_id FROM bike_images WHERE id = ?", (rs, i) -> rs.getLong("model_id"), imageId)
                .stream().findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Photo not found"));
        jdbc.update("UPDATE bike_images SET is_primary = (id = ?) WHERE model_id = ?", imageId, modelId);
        audit.log(adminId, "IMAGE_PRIMARY", "BIKE_MODEL", String.valueOf(modelId), Map.of("imageId", imageId));
    }
}
