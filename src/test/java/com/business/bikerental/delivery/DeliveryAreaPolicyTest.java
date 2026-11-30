package com.business.bikerental.delivery;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DeliveryAreaPolicyTest {
    // Pondicherry centre and two reference points (distances cross-checked independently)
    static final double CLAT = 11.9416, CLNG = 79.8083;

    @Test void distanceMatchesIndependentCalculation() {
        assertEquals(7.20, GeoUtil.distanceKm(CLAT, CLNG, 12.0063, 79.8101), 0.05);       // Auroville area
        assertEquals(0.0, GeoUtil.distanceKm(CLAT, CLNG, CLAT, CLNG), 1e-9);
        assertEquals(1.0, GeoUtil.distanceKm(0, 0, 0, 1) / 111.195, 0.01);                // 1 degree of longitude at the equator
    }

    @Test void noRestrictionConfiguredAllowsEverything() {
        assertNull(DeliveryAreaPolicy.evaluate(true, 40.0, 70.0, null, null, null));
        assertNull(DeliveryAreaPolicy.evaluate(true, null, null, null, null, null));
    }

    @Test void shopPickupIsNeverRestricted() {
        assertNull(DeliveryAreaPolicy.evaluate(false, 40.0, 70.0, CLAT, CLNG, 10.0));
        assertNull(DeliveryAreaPolicy.evaluate(false, null, null, CLAT, CLNG, 10.0));
    }

    @Test void insideAndOutsideTheRadius() {
        assertNull(DeliveryAreaPolicy.evaluate(true, 12.0063, 79.8101, CLAT, CLNG, 10.0));                       // 7.2 km <= 10
        assertEquals("OUT_OF_SERVICE_AREA", DeliveryAreaPolicy.evaluate(true, 12.0063, 79.8101, CLAT, CLNG, 5.0)); // 7.2 km > 5
        assertEquals("OUT_OF_SERVICE_AREA", DeliveryAreaPolicy.evaluate(true, 13.0827, 80.2707, CLAT, CLNG, 25.0)); // Chennai
    }

    @Test void restrictedAreaDemandsAPin() {
        assertEquals("PIN_REQUIRED", DeliveryAreaPolicy.evaluate(true, null, null, CLAT, CLNG, 10.0));
    }

    @Test void halfACoordinateIsRejectedEvenWithoutARestriction() {
        assertEquals("BAD_COORDINATES", DeliveryAreaPolicy.evaluate(true, 11.9, null, null, null, null));
        assertEquals("BAD_COORDINATES", DeliveryAreaPolicy.evaluate(true, null, 79.8, CLAT, CLNG, 10.0));
    }
}
