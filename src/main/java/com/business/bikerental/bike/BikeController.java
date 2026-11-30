package com.business.bikerental.bike;

import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.ApiResponse;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

/** Public read-only catalogue. Uses explicit SQL projections (no entity graph) to avoid N+1 on list pages. */
@RestController
@RequestMapping("/api/v1/bikes")
public class BikeController {
    public record Summary(long id, String name, String brand, String category, int engineCc, String transmission,
                          BigDecimal pricePerDay, String imageUrl) {}

    public record Detail(Summary summary, String fuelType, BigDecimal mileageKmpl, String description,
                         BigDecimal securityDeposit, List<String> images) {}

    private final JdbcTemplate jdbc;

    public BikeController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String SUMMARY_SQL = """
            SELECT m.id, m.name, m.brand, c.name AS category, m.engine_cc, m.transmission, m.price_per_day,
                   (SELECT i.url FROM bike_images i WHERE i.model_id = m.id ORDER BY i.is_primary DESC, i.sort_order LIMIT 1) AS image_url
            FROM bike_models m JOIN bike_categories c ON c.id = m.category_id
            WHERE m.active = 1""";

    @GetMapping
    public ApiResponse<List<Summary>> list(@RequestParam(required = false) String category) {
        String sql = SUMMARY_SQL + (category == null ? "" : " AND c.slug = ?") + " ORDER BY m.price_per_day, m.name LIMIT 200";
        Object[] args = category == null ? new Object[0] : new Object[]{category};
        return ApiResponse.ok(jdbc.query(sql, (rs, i) -> summary(rs), args));
    }

    @GetMapping("/categories")
    public ApiResponse<List<Map<String, Object>>> categories() {
        return ApiResponse.ok(jdbc.queryForList("SELECT id, name, slug FROM bike_categories ORDER BY name"));
    }

    @GetMapping("/{id}")
    public ApiResponse<Detail> detail(@PathVariable long id) {
        var found = jdbc.query(SUMMARY_SQL + " AND m.id = ?", (rs, i) -> summary(rs), id);
        if (found.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "BIKE_NOT_FOUND", "Bike not found");
        var extra = jdbc.queryForMap("SELECT fuel_type, mileage_kmpl, description, security_deposit FROM bike_models WHERE id = ?", id);
        List<String> images = jdbc.queryForList("SELECT url FROM bike_images WHERE model_id = ? ORDER BY is_primary DESC, sort_order", String.class, id);
        return ApiResponse.ok(new Detail(found.get(0), (String) extra.get("fuel_type"), (BigDecimal) extra.get("mileage_kmpl"),
                (String) extra.get("description"), (BigDecimal) extra.get("security_deposit"), images));
    }

    private static Summary summary(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Summary(rs.getLong("id"), rs.getString("name"), rs.getString("brand"), rs.getString("category"),
                rs.getInt("engine_cc"), rs.getString("transmission"), rs.getBigDecimal("price_per_day"), rs.getString("image_url"));
    }
}
