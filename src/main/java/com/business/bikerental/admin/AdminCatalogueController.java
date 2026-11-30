package com.business.bikerental.admin;

import com.business.bikerental.admin.CatalogueAdminService.ImageRow;
import com.business.bikerental.admin.CatalogueAdminService.ModelRow;
import com.business.bikerental.common.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** Owner-only (SecurityConfig: /api/v1/admin/** requires ROLE_ADMIN). */
@RestController
@RequestMapping("/api/v1/admin/bikes")
public class AdminCatalogueController {
    public record CategoryRequest(@NotBlank @Size(max = 60) String name) {}

    private final CatalogueAdminService catalogue;

    public AdminCatalogueController(CatalogueAdminService catalogue) {
        this.catalogue = catalogue;
    }

    @GetMapping("/models")
    public ApiResponse<List<ModelRow>> models() { return ApiResponse.ok(catalogue.models()); }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> createCategory(Authentication a, @Valid @RequestBody CategoryRequest req) {
        return ApiResponse.ok(catalogue.createCategory((Long) a.getPrincipal(), req.name()));
    }

    @PostMapping(value = "/models/{id}/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ImageRow> addImage(Authentication a, @PathVariable long id, @RequestParam("file") MultipartFile file) {
        return ApiResponse.ok(catalogue.addImage((Long) a.getPrincipal(), id, file));
    }

    @DeleteMapping("/images/{imageId}")
    public ApiResponse<String> deleteImage(Authentication a, @PathVariable long imageId) {
        catalogue.deleteImage((Long) a.getPrincipal(), imageId);
        return ApiResponse.ok("DELETED");
    }

    @PutMapping("/images/{imageId}/primary")
    public ApiResponse<String> setPrimary(Authentication a, @PathVariable long imageId) {
        catalogue.setPrimary((Long) a.getPrincipal(), imageId);
        return ApiResponse.ok("PRIMARY");
    }
}
