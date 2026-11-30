package com.business.bikerental.auth;

import static org.junit.jupiter.api.Assertions.*;

import java.security.SecureRandom;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** Pure tests (no Spring, no Docker). */
class OtpCodesTest {
    @Test
    void codesAreAlwaysSixDigitsEvenWithLeadingZeros() {
        SecureRandom r = new SecureRandom();
        for (int i = 0; i < 2000; i++) assertTrue(OtpCodes.newCode(r).matches("^[0-9]{6}$"));
        assertEquals("004217", String.format("%06d", 4217));
    }

    @Test
    void onlyTheRightCodeWithTheRightSaltMatches() {
        String salt = OtpCodes.newSalt(new SecureRandom()), hash = OtpCodes.hash(salt, "123456");
        assertTrue(OtpCodes.matches(salt, "123456", hash));
        assertFalse(OtpCodes.matches(salt, "123457", hash));
        assertFalse(OtpCodes.matches(OtpCodes.newSalt(new SecureRandom()), "123456", hash));
        assertEquals(64, hash.length());
        assertFalse(hash.contains("123456"));
    }

    @Test
    void saltsDiffer() {
        SecureRandom r = new SecureRandom();
        assertNotEquals(OtpCodes.newSalt(r), OtpCodes.newSalt(r));
    }

    @Test
    void emailIsMaskedForDisplay() {
        assertEquals("a***@gmail.com", OtpCodes.maskEmail("asha.k@gmail.com"));
        assertEquals("a***@x.com", OtpCodes.maskEmail("a@x.com"));
        assertEquals("***@x.com", OtpCodes.maskEmail("@x.com"));
        assertEquals("***", OtpCodes.maskEmail("not-an-email"));
        assertEquals("***", OtpCodes.maskEmail(null));
    }

    @Test
    void shapeCheckRejectsJunkBeforeAnyLookup() {
        for (String bad : new String[]{null, "", "12345", "1234567", "12345a", " 123456", "12 456"}) assertFalse(OtpCodes.isWellFormed(bad), String.valueOf(bad));
        assertTrue(OtpCodes.isWellFormed("000000"));
    }
}
