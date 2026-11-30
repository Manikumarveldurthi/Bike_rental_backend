package com.business.bikerental.delivery;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import java.math.BigDecimal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Owner-configurable delivery service area (settings delivery.center_lat / delivery.center_lng / delivery.max_radius_km).
 * Not configured => no restriction. Enforced on the SERVER: a customer cannot bypass it by editing the browser.
 */
@Component
public class DeliveryAreaPolicy {
    private final BusinessSettings settings;

    public DeliveryAreaPolicy(BusinessSettings settings) {
        this.settings = settings;
    }

    /** Pure decision logic. @return null if allowed, otherwise a stable error code. */
    public static String evaluate(boolean delivery, Double lat, Double lng, Double centerLat, Double centerLng, Double radiusKm) {
        if (!delivery) return null;
        if ((lat == null) != (lng == null)) return "BAD_COORDINATES";
        boolean restricted = centerLat != null && centerLng != null && radiusKm != null;
        if (!restricted) return null;
        if (lat == null) return "PIN_REQUIRED";
        return GeoUtil.distanceKm(centerLat, centerLng, lat, lng) <= radiusKm ? null : "OUT_OF_SERVICE_AREA";
    }

    public void check(boolean delivery, BigDecimal lat, BigDecimal lng) {
        Double cLat = dbl(settings.getDecimal("delivery.center_lat", null));
        Double cLng = dbl(settings.getDecimal("delivery.center_lng", null));
        Double radius = dbl(settings.getDecimal("delivery.max_radius_km", null));
        String code = evaluate(delivery, dbl(lat), dbl(lng), cLat, cLng, radius);
        if (code == null) return;
        String msg = switch (code) {
            case "PIN_REQUIRED" -> "Please drop a pin on the map so we can check your delivery location.";
            case "OUT_OF_SERVICE_AREA" -> "Sorry, that location is outside our delivery area (we deliver within " + radius.intValue() + " km). You can choose shop pickup instead.";
            default -> "Delivery location is incomplete.";
        };
        throw new ApiException(HttpStatus.BAD_REQUEST, code, msg);
    }

    private static Double dbl(BigDecimal v) { return v == null ? null : v.doubleValue(); }
}
