package com.business.bikerental.refund;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Pure tests (no Spring, no Docker). */
class RefundPolicyTest {
    private static RefundPolicy p(String s) { return RefundPolicy.parse(s).orElseThrow(); }

    @Test
    void picksTheHighestTierThatFits() {
        RefundPolicy policy = p("48:100,24:50,0:0");
        assertEquals(100, policy.percentFor(72));
        assertEquals(100, policy.percentFor(48));        // boundary counts for the better tier
        assertEquals(50, policy.percentFor(47.9));
        assertEquals(50, policy.percentFor(24));
        assertEquals(0, policy.percentFor(23.99));
        assertEquals(0, policy.percentFor(0));
    }

    @Test
    void orderInTheSettingDoesNotMatter() {
        assertEquals(50, p("0:0,24:50,48:100").percentFor(30));
    }

    @Test
    void laterThanEveryTierMeansNoRefund() {
        assertEquals(0, p("48:100,24:50").percentFor(2));
    }

    @Test
    void malformedOrAmbiguousSettingsAreRejectedNotGuessed() {
        for (String bad : new String[]{null, "", "  ", "abc", "48", "48:101", "48:-1", "-1:50", "24:50,24:80", "48:100,,24:50", "48:100:5"}) {
            assertTrue(RefundPolicy.parse(bad).isEmpty(), "should reject: " + bad);
        }
    }

    @Test
    void amountsRoundToPaise() {
        assertEquals(new BigDecimal("500.00"), RefundPolicy.refundAmount(new BigDecimal("1000.00"), 50));
        assertEquals(new BigDecimal("330.00"), RefundPolicy.refundAmount(new BigDecimal("999.99"), 33));   // 329.9967
        assertEquals(new BigDecimal("50.03"), RefundPolicy.refundAmount(new BigDecimal("100.05"), 50));    // 50.025 rounds half up
    }
}
