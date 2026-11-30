package com.business.bikerental.availability;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class SlotCalculatorTest {
    private static LocalDateTime t(int h, int m) { return LocalDateTime.of(2030, 1, 1, h, m); }

    private static boolean overlaps(List<LocalDateTime> a, List<LocalDateTime> b) {
        return a.stream().anyMatch(b::contains);
    }

    @Test
    void slotsCoverRentalPlusBufferOnBothSides() {
        assertEquals(List.of(t(8, 0), t(9, 0), t(10, 0), t(11, 0)), SlotCalculator.slots(t(9, 0), t(11, 0), 60));
    }

    @Test
    void partialHoursRoundOutwards() {
        // 09:30-10:15 with 60 min buffer => 08:30..11:15 => slots 08,09,10,11
        assertEquals(List.of(t(8, 0), t(9, 0), t(10, 0), t(11, 0)), SlotCalculator.slots(t(9, 30), t(10, 15), 60));
    }

    @Test
    void backToBackWithoutGapConflicts() {
        assertTrue(overlaps(SlotCalculator.slots(t(9, 0), t(11, 0), 60), SlotCalculator.slots(t(11, 0), t(13, 0), 60)));
    }

    @Test
    void twoBufferGapIsCompatible() {
        assertFalse(overlaps(SlotCalculator.slots(t(9, 0), t(11, 0), 60), SlotCalculator.slots(t(13, 0), t(15, 0), 60)));
    }

    @Test
    void zeroBufferAllowsExactAdjacency() {
        assertFalse(overlaps(SlotCalculator.slots(t(9, 0), t(11, 0), 0), SlotCalculator.slots(t(11, 0), t(13, 0), 0)));
    }
}
