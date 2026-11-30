package com.business.bikerental.review;

import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.common.response.PageResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Reviews are only possible for the customer's own COMPLETED rental, once per rental (database unique key), so ratings
 * cannot be faked by people who never rented. The public sees first name + last initial only. The owner can hide a review.
 */
@Service
public class ReviewService {
    public static final Set<String> STATUSES = Set.of("PUBLISHED", "HIDDEN");

    public record PublicReview(long id, int rating, String comment, String name, Instant createdAt) {}
    public record Summary(BigDecimal average, long count, long[] distribution) {}      // distribution[0] = number of 1-star ... [4] = 5-star
    public record ModelReviews(Summary summary, PageResult<PublicReview> reviews) {}
    public record MyReview(String reference, int rating, String comment, String status) {}
    public record AdminReview(long id, String reference, String bike, String customer, int rating, String comment, String status, Instant createdAt) {}

    private final JdbcTemplate jdbc;

    public ReviewService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public MyReview submit(Long userId, String reference, int rating, String comment) {
        if (rating < 1 || rating > 5) throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_RATING", "Rating must be between 1 and 5");
        String text = comment == null || comment.isBlank() ? null : comment.trim();
        if (text != null && text.length() > 1000) throw new ApiException(HttpStatus.BAD_REQUEST, "COMMENT_TOO_LONG", "Please keep your review under 1000 characters");

        var b = jdbc.query("SELECT id, model_id, status FROM bookings WHERE reference = ? AND user_id = ?",
                (rs, i) -> new Object[]{rs.getLong(1), rs.getLong(2), rs.getString(3)}, reference, userId).stream().findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BOOKING_NOT_FOUND", "Booking not found"));
        if (!"COMPLETED".equals(b[2])) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_COMPLETED", "You can review a bike after your rental is completed");
        }
        try {
            jdbc.update("INSERT INTO reviews (booking_id, user_id, model_id, rating, comment) VALUES (?,?,?,?,?)", b[0], userId, b[1], rating, text);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REVIEWED", "You have already reviewed this rental");
        }
        return new MyReview(reference, rating, text, "PUBLISHED");
    }

    public List<MyReview> mine(Long userId) {
        return jdbc.query("""
                SELECT b.reference, r.rating, r.comment, r.status FROM reviews r JOIN bookings b ON b.id = r.booking_id
                WHERE r.user_id = ? ORDER BY r.id DESC LIMIT 200""",
                (rs, i) -> new MyReview(rs.getString(1), rs.getInt(2), rs.getString(3), rs.getString(4)), userId);
    }

    public ModelReviews forModel(long modelId, int page, int size) {
        page = PageResult.clampPage(page);
        size = PageResult.clampSize(size);
        long[] dist = new long[5];
        long[] count = {0};
        long[] sum = {0};
        jdbc.query("SELECT rating, COUNT(*) FROM reviews WHERE model_id = ? AND status = 'PUBLISHED' GROUP BY rating", rs -> {
            int star = rs.getInt(1);
            long n = rs.getLong(2);
            dist[star - 1] = n;
            count[0] += n;
            sum[0] += n * star;
        }, modelId);
        BigDecimal avg = count[0] == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(sum[0]).divide(BigDecimal.valueOf(count[0]), 1, RoundingMode.HALF_UP);
        List<PublicReview> items = jdbc.query("""
                SELECT r.id, r.rating, r.comment, u.full_name, r.created_at FROM reviews r JOIN users u ON u.id = r.user_id
                WHERE r.model_id = ? AND r.status = 'PUBLISHED' ORDER BY r.id DESC LIMIT ? OFFSET ?""",
                (rs, i) -> new PublicReview(rs.getLong(1), rs.getInt(2), rs.getString(3), publicName(rs.getString(4)),
                        rs.getObject(5, LocalDateTime.class).toInstant(ZoneOffset.UTC)), modelId, size, page * size);
        return new ModelReviews(new Summary(avg, count[0], dist), new PageResult<>(items, count[0], page, size));
    }

    public PageResult<AdminReview> adminList(String status, int page, int size) {
        page = PageResult.clampPage(page);
        size = PageResult.clampSize(size);
        String where = status != null && STATUSES.contains(status) ? " WHERE r.status = ?" : "";
        List<Object> args = new ArrayList<>();
        if (!where.isEmpty()) args.add(status);
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM reviews r" + where, Long.class, args.toArray());
        args.add(size);
        args.add(page * size);
        List<AdminReview> rows = jdbc.query("""
                SELECT r.id, b.reference, m.name, u.full_name, r.rating, r.comment, r.status, r.created_at
                FROM reviews r JOIN bookings b ON b.id = r.booking_id JOIN bike_models m ON m.id = r.model_id JOIN users u ON u.id = r.user_id"""
                + where + " ORDER BY r.id DESC LIMIT ? OFFSET ?",
                (rs, i) -> new AdminReview(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5), rs.getString(6),
                        rs.getString(7), rs.getObject(8, LocalDateTime.class).toInstant(ZoneOffset.UTC)), args.toArray());
        return new PageResult<>(rows, total == null ? 0 : total, page, size);
    }

    public void setStatus(long id, String status) {
        if (!STATUSES.contains(status)) throw new ApiException(HttpStatus.BAD_REQUEST, "BAD_STATUS", "Status must be PUBLISHED or HIDDEN");
        if (jdbc.update("UPDATE reviews SET status = ? WHERE id = ?", status, id) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_NOT_FOUND", "Review not found");
        }
    }

    /** "Asha Kumar" -> "Asha K."; a single name stays as is; blank -> "Customer". Never exposes email, phone or full surname. */
    public static String publicName(String fullName) {
        if (fullName == null || fullName.isBlank()) return "Customer";
        String[] parts = fullName.trim().split("\\s+");
        if (parts.length == 1) return parts[0];
        String last = parts[parts.length - 1];
        return parts[0] + " " + Character.toUpperCase(last.charAt(0)) + ".";
    }
}
