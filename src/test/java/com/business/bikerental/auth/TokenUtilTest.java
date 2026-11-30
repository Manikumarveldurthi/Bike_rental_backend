package com.business.bikerental.auth;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TokenUtilTest {
    @Test void tokensAreUrlSafe43CharsAndUnique() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String t = TokenUtil.newToken();
            assertEquals(43, t.length());
            assertTrue(t.matches("[A-Za-z0-9_-]{43}"), t);
            assertTrue(seen.add(t));
        }
    }

    @Test void sha256MatchesKnownVectors() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", TokenUtil.sha256Hex("abc"));
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", TokenUtil.sha256Hex(""));
    }

    @Test void storedHashIsNotTheToken() {
        String t = TokenUtil.newToken();
        assertNotEquals(t, TokenUtil.sha256Hex(t));
        assertEquals(64, TokenUtil.sha256Hex(t).length());
    }
}
