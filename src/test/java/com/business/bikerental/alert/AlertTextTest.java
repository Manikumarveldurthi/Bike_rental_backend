package com.business.bikerental.alert;

import static org.junit.jupiter.api.Assertions.*;

import com.business.bikerental.notification.NotificationType;
import com.business.bikerental.notification.NotificationType.Audience;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Pure tests (no Spring, no Docker). */
class AlertTextTest {
    private static final Map<String, String> V = Map.ofEntries(
            Map.entry("reference", "PR12345"), Map.entry("name", "Asha Kumar"), Map.entry("phone", "9876543210"), Map.entry("bike", "Activa 6G"),
            Map.entry("pickupDate", "5 Dec 2026"), Map.entry("pickupTime", "9:00 AM"), Map.entry("returnDate", "6 Dec 2026"), Map.entry("returnTime", "9:00 AM"),
            Map.entry("location", "12 Beach Rd"), Map.entry("amount", "Rs. 1500"), Map.entry("payStatus", "Advance paid Rs. 500, balance Rs. 1000"));

    @Test
    void newBookingRingsAndSaysWhoWhatWhen() {
        var t = AlertText.of(NotificationType.NEW_BOOKING, V);
        assertEquals("HIGH", t.priority());
        assertEquals("New booking PR12345", t.title());
        assertTrue(t.body().contains("Activa 6G") && t.body().contains("Asha Kumar") && t.body().contains("9876543210") && t.body().contains("5 Dec 2026 9:00 AM"));
    }

    @Test
    void everyOwnerNotificationHasItsOwnCompleteAlertAndNoLeftoverPlaceholders() {
        for (NotificationType type : NotificationType.values()) {
            if (type.audience() != Audience.OWNER) continue;
            var t = AlertText.of(type, V);
            assertFalse(t.title().isBlank(), type.name());
            assertFalse(t.body().isBlank(), type.name());
            assertFalse(t.title().contains("{") || t.body().contains("{"), type.name() + " has an unfilled placeholder");
            assertTrue(t.title().contains("PR12345"), type.name() + " title should name the booking");
            assertTrue(t.priority().equals("HIGH") || t.priority().equals("NORMAL"));
        }
    }

    @Test
    void urgentThingsRingAndRemindersOnlyChime() {
        for (NotificationType t : new NotificationType[]{NotificationType.NEW_BOOKING, NotificationType.OWNER_OVERDUE, NotificationType.FAILED_DELIVERY_OWNER,
                NotificationType.PAYMENT_FAILED_OWNER, NotificationType.REFUND_REQUIRED_OWNER, NotificationType.REFUND_FAILED_OWNER}) {
            assertEquals("HIGH", AlertText.of(t, V).priority(), t.name());
        }
        assertEquals("NORMAL", AlertText.of(NotificationType.OWNER_DELIVERY_REMINDER, V).priority());
        assertEquals("NORMAL", AlertText.of(NotificationType.OWNER_RETURN_REMINDER, V).priority());
    }

    @Test
    void missingValuesNeverLeakNullOrBraces() {
        var t = AlertText.of(NotificationType.NEW_BOOKING, Map.of("reference", "PR1"));
        assertFalse(t.body().contains("null") || t.body().contains("{"));
        assertEquals("New booking PR1", t.title());
    }

    @Test
    void longTextFitsTheColumns() {
        var t = AlertText.of(NotificationType.FAILED_DELIVERY_OWNER, Map.of("reference", "PR1", "name", "N", "phone", "1", "location", "x".repeat(900)));
        assertTrue(t.body().length() <= 380);
    }
}
