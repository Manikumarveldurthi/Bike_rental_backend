package com.business.bikerental.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;

/** Pure helpers for one-time codes (no I/O), unit-tested. The code is only ever stored as a salted hash. */
public final class OtpCodes {
    private OtpCodes() {}

    /** Always exactly 6 digits, leading zeros kept ("004217"). */
    public static String newCode(SecureRandom random) {
        return String.format("%06d", random.nextInt(1_000_000));
    }

    public static String newSalt(SecureRandom random) {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    public static String hash(String salt, String code) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((salt + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Constant-time comparison, so response timing cannot hint at how close a guess was. */
    public static boolean matches(String salt, String code, String expectedHash) {
        return MessageDigest.isEqual(hash(salt, code).getBytes(StandardCharsets.UTF_8), expectedHash.getBytes(StandardCharsets.UTF_8));
    }

    /** "asha.k@gmail.com" -> "a***@gmail.com": enough for the customer to recognise it, not enough to leak it. */
    public static String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        int at = email.indexOf('@');
        return (at == 0 ? "" : email.substring(0, 1)) + "***" + email.substring(at);
    }

    public static boolean isWellFormed(String code) {
        return code != null && code.matches("^[0-9]{6}$");
    }
}
