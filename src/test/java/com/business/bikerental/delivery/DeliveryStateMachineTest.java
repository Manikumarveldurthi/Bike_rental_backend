package com.business.bikerental.delivery;

import static com.business.bikerental.delivery.DeliveryStateMachine.Status.*;
import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.delivery.DeliveryStateMachine.Status;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class DeliveryStateMachineTest {
    @Test
    void happyPathFollowsTheOwnersWorkflowForDeliveredBookings() {
        Status[] path = {CONFIRMED, ASSIGNED, OUT_FOR_DELIVERY, DELIVERED, RENTAL_ACTIVE, RETURN_PENDING, RETURNED, COMPLETED};
        for (int i = 0; i + 1 < path.length; i++) assertTrue(DeliveryStateMachine.allowed(path[i], path[i + 1], true), path[i] + "->" + path[i + 1]);
    }

    @Test
    void stepsCannotBeSkippedOrReversed() {
        assertFalse(DeliveryStateMachine.allowed(CONFIRMED, DELIVERED, true));
        assertFalse(DeliveryStateMachine.allowed(ASSIGNED, RENTAL_ACTIVE, true));
        assertFalse(DeliveryStateMachine.allowed(DELIVERED, OUT_FOR_DELIVERY, true));
        assertFalse(DeliveryStateMachine.allowed(COMPLETED, RETURNED, true));
        assertTrue(DeliveryStateMachine.next(COMPLETED, true).isEmpty());
    }

    @Test
    void failedDeliveryCanRetryOrReassign() {
        assertTrue(DeliveryStateMachine.allowed(OUT_FOR_DELIVERY, FAILED_DELIVERY, true));
        assertTrue(DeliveryStateMachine.allowed(FAILED_DELIVERY, OUT_FOR_DELIVERY, true));
        assertTrue(DeliveryStateMachine.allowed(FAILED_DELIVERY, ASSIGNED, true));
    }

    @Test
    void shopPickupSkipsTheDeliveryLeg() {
        assertTrue(DeliveryStateMachine.allowed(ASSIGNED, DELIVERED, false));
        assertFalse(DeliveryStateMachine.allowed(ASSIGNED, OUT_FOR_DELIVERY, false));
    }

    @Test
    void staffCannotCompleteAndAssignmentIsNeverAStatusAction() {
        assertFalse(DeliveryStateMachine.actionable(RETURNED, true, false).contains(COMPLETED));
        assertTrue(DeliveryStateMachine.actionable(RETURNED, true, true).contains(COMPLETED));
        assertFalse(DeliveryStateMachine.actionable(CONFIRMED, true, true).contains(ASSIGNED));
        assertFalse(DeliveryStateMachine.actionable(FAILED_DELIVERY, true, true).contains(ASSIGNED));
    }

    @Test
    void mapsUrlPrefersCoordinatesThenEncodedAddress() {
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=11.9341,79.8309",
                DeliveryStateMachine.mapsUrl(new BigDecimal("11.9341"), new BigDecimal("79.8309"), "ignored"));
        assertEquals("https://www.google.com/maps/dir/?api=1&destination=12+Rue+Dumas%2C+White+Town",
                DeliveryStateMachine.mapsUrl(null, null, "12 Rue Dumas, White Town"));
        assertNull(DeliveryStateMachine.mapsUrl(null, null, " "));
    }
}
