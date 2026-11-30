package com.business.bikerental.auth;

import com.business.bikerental.auth.AuthDtos.*;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.security.JwtService;
import com.business.bikerental.user.*;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {
    private final UserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AccountTokenService accountTokens;

    public AuthService(UserRepository users, RoleRepository roles, PasswordEncoder encoder, JwtService jwt, AccountTokenService accountTokens) {
        this.accountTokens = accountTokens;
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    @Transactional
    public AuthResponse register(RegisterRequest req) {
        String email = normalize(req.email());
        if (users.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "An account with this email already exists");
        }
        if (users.existsByPhone(req.phone())) {
            throw new ApiException(HttpStatus.CONFLICT, "PHONE_TAKEN", "An account with this mobile number already exists");
        }
        User user = new User(email, req.phone(), req.fullName().trim(), encoder.encode(req.password()));
        user.getRoles().add(roles.findByName("CUSTOMER")
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role missing; run migrations")));
        User saved = users.save(user);
        accountTokens.sendEmailVerification(saved.getId());
        return issueTokens(saved);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest req) {
        User user = users.findByEmail(normalize(req.email()))
                .filter(User::isEnabled)
                .filter(u -> encoder.matches(req.password(), u.getPasswordHash()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid email or password"));
        return issueTokens(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshRequest req) {
        try {
            Claims claims = jwt.parse(req.refreshToken());
            if (!JwtService.TYPE_REFRESH.equals(claims.get("typ", String.class))) {
                throw new JwtException("not a refresh token");
            }
            User user = users.findById(Long.valueOf(claims.getSubject()))
                    .filter(User::isEnabled)
                    .orElseThrow(() -> new JwtException("user unavailable"));
            // Sessions started before a password change/reset are no longer valid (iat has 1-second precision).
            if (SessionRevocation.isRevoked(claims.getIssuedAt().toInstant(), user.getTokensValidAfter())) {
                throw new JwtException("session revoked");
            }
            return issueTokens(user);
        } catch (JwtException | IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "Session expired. Please sign in again.");
        }
    }

    private AuthResponse issueTokens(User user) {
        UserSummary summary = UserSummary.from(user);
        return new AuthResponse(jwt.createAccessToken(user.getId(), summary.roles()), jwt.createRefreshToken(user.getId()),
                "Bearer", jwt.accessTtlSeconds(), summary);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
