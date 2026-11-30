package com.business.bikerental.review;

import com.business.bikerental.common.response.ApiResponse;
import com.business.bikerental.common.response.PageResult;
import com.business.bikerental.review.ReviewService.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ReviewController {
    public record SubmitRequest(@NotBlank @Size(max = 16) String reference, @Min(1) @Max(5) int rating, @Size(max = 1000) String comment) {}
    public record StatusRequest(@NotBlank String status) {}

    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    /** Public (GET /api/v1/bikes/** is open): rating summary + a page of published reviews. */
    @GetMapping("/bikes/{modelId}/reviews")
    public ApiResponse<ModelReviews> forModel(@PathVariable long modelId, @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        return ApiResponse.ok(reviews.forModel(modelId, page, size));
    }

    @PostMapping("/reviews")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<MyReview> submit(Authentication auth, @Valid @RequestBody SubmitRequest req) {
        return ApiResponse.ok(reviews.submit((Long) auth.getPrincipal(), req.reference(), req.rating(), req.comment()));
    }

    @GetMapping("/customers/reviews")
    public ApiResponse<List<MyReview>> mine(Authentication auth) {
        return ApiResponse.ok(reviews.mine((Long) auth.getPrincipal()));
    }

    // ---- owner moderation (ROLE_ADMIN via /api/v1/admin/**) ----
    @GetMapping("/admin/reviews")
    public ApiResponse<PageResult<AdminReview>> adminList(@RequestParam(required = false) String status,
                                                          @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(reviews.adminList(status, page, size));
    }

    @PutMapping("/admin/reviews/{id}/status")
    public ApiResponse<Void> setStatus(@PathVariable long id, @Valid @RequestBody StatusRequest req) {
        reviews.setStatus(id, req.status());
        return ApiResponse.ok(null);
    }
}
