package com.business.bikerental.review;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Pure test: what the public may see of a reviewer. */
class ReviewNameTest {
    @Test
    void showsFirstNameAndLastInitialOnly() {
        assertEquals("Asha K.", ReviewService.publicName("Asha Kumar"));
        assertEquals("Ravi S.", ReviewService.publicName("  ravi   Kumar  sharma "));
        assertEquals("Meena", ReviewService.publicName("Meena"));
        assertEquals("Customer", ReviewService.publicName("   "));
        assertEquals("Customer", ReviewService.publicName(null));
    }
}
