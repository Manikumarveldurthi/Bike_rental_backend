package com.business.bikerental.wishlist;

import com.business.bikerental.bike.BikeController.Summary;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** Saved bikes. Add/remove are idempotent (hitting the heart twice never errors or duplicates). */
@RestController
@RequestMapping("/api/v1/customers/wishlist")
public class WishlistController {
    private static final int MAX_SAVED = 100;
    private final JdbcTemplate jdbc;

    public WishlistController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Just the ids, so every bike card can show a filled/empty heart with one request. */
    @GetMapping("/ids")
    public ApiResponse<List<Long>> ids(Authentication auth) {
        return ApiResponse.ok(jdbc.queryForList("SELECT model_id FROM wishlists WHERE user_id = ?", Long.class, uid(auth)));
    }

    /** Saved bikes (only models that are still active), newest first. */
    @GetMapping
    public ApiResponse<List<Summary>> list(Authentication auth) {
        return ApiResponse.ok(jdbc.query("""
                SELECT m.id, m.name, m.brand, c.name AS category, m.engine_cc, m.transmission, m.price_per_day,
                       (SELECT i.url FROM bike_images i WHERE i.model_id = m.id ORDER BY i.is_primary DESC, i.sort_order LIMIT 1) AS image_url
                FROM wishlists w JOIN bike_models m ON m.id = w.model_id JOIN bike_categories c ON c.id = m.category_id
                WHERE w.user_id = ? AND m.active = 1 ORDER BY w.created_at DESC LIMIT 100""",
                (rs, i) -> new Summary(rs.getLong("id"), rs.getString("name"), rs.getString("brand"), rs.getString("category"),
                        rs.getInt("engine_cc"), rs.getString("transmission"), rs.getBigDecimal("price_per_day"), rs.getString("image_url")),
                uid(auth)));
    }

    @PutMapping("/{modelId}")
    public ApiResponse<Void> add(Authentication auth, @PathVariable long modelId) {
        Long active = jdbc.queryForObject("SELECT COUNT(*) FROM bike_models WHERE id = ? AND active = 1", Long.class, modelId);
        if (active == null || active == 0) throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike not found");
        Long saved = jdbc.queryForObject("SELECT COUNT(*) FROM wishlists WHERE user_id = ?", Long.class, uid(auth));
        boolean already = Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM wishlists WHERE user_id = ? AND model_id = ?", Boolean.class, uid(auth), modelId));
        if (!already && saved != null && saved >= MAX_SAVED) {
            throw new ApiException(HttpStatus.CONFLICT, "WISHLIST_FULL", "You can save up to " + MAX_SAVED + " bikes. Remove one first.");
        }
        jdbc.update("INSERT IGNORE INTO wishlists (user_id, model_id) VALUES (?, ?)", uid(auth), modelId);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/{modelId}")
    public ApiResponse<Void> remove(Authentication auth, @PathVariable long modelId) {
        jdbc.update("DELETE FROM wishlists WHERE user_id = ? AND model_id = ?", uid(auth), modelId);
        return ApiResponse.ok(null);
    }

    private static Long uid(Authentication a) { return (Long) a.getPrincipal(); }
}
