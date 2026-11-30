package com.business.bikerental.auth;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

/** "Log out everywhere": a refresh token is dead if it was issued before the user's last password change/reset. */
public final class SessionRevocation {
    private SessionRevocation() {}

    /** JWT iat has 1-second precision, so the cut-off is truncated to the second: a login in the same second as the reset still works. */
    public static boolean isRevoked(Instant issuedAt, Instant tokensValidAfter) {
        return tokensValidAfter != null && issuedAt.isBefore(tokensValidAfter.truncatedTo(ChronoUnit.SECONDS));
    }
}
