package com.business.bikerental.common;

import com.business.bikerental.common.response.ApiResponse;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public, read-only facts the website needs to answer customers accurately (FAQ, delivery-area check, footer).
 * Only owner-chosen, customer-facing values are exposed. Secrets, owner WhatsApp/email and notification settings never appear.
 * Values the owner has not set are simply omitted, so the website falls back to generic wording instead of guessing.
 */
@RestController
@RequestMapping("/api/v1/public")
public class PublicInfoController {
    private final BusinessSettings settings;

    public PublicInfoController(BusinessSettings settings) {
        this.settings = settings;
    }

    @GetMapping("/info")
    public ApiResponse<Map<String, Object>> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        putText(m, "city", settings.get("business.city"));
        putText(m, "contactPhone", settings.get("business.contact_phone"));
        putText(m, "contactEmail", settings.get("business.contact_email"));
        putText(m, "address", settings.get("business.address"));
        putNumber(m, "deliveryCharge", settings.getDecimal("pricing.delivery_charge", null));
        putNumber(m, "taxPercent", settings.getDecimal("pricing.tax_percent", null));
        putNumber(m, "advancePercent", settings.getDecimal("payment.advance_percent", null));
        putNumber(m, "deliveryCenterLat", settings.getDecimal("delivery.center_lat", null));
        putNumber(m, "deliveryCenterLng", settings.getDecimal("delivery.center_lng", null));
        putNumber(m, "maxRadiusKm", settings.getDecimal("delivery.max_radius_km", null));
        m.put("holdMinutes", settings.getInt("booking.hold_ttl_minutes", 15));
        m.put("paymentWindowMinutes", settings.getInt("booking.payment_window_minutes", 20));
        m.put("bufferMinutes", settings.getInt("booking.buffer_minutes", 60));
        return ApiResponse.ok(m);
    }

    private static void putText(Map<String, Object> m, String key, String value) {
        if (value != null && !value.isBlank()) m.put(key, value.trim());
    }

    private static void putNumber(Map<String, Object> m, String key, BigDecimal value) {
        if (value != null) m.put(key, value);
    }
}
