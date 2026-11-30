package com.business.bikerental.auth;

import com.business.bikerental.audit.AuditService;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Password-reset and email-verification links.
 *  - Request endpoints reveal nothing about whether an account exists (same response either way).
 *  - Max 3 links per account per hour (stops email-bombing someone); a new link supersedes older ones.
 *  - Redeeming locks the token row, so two simultaneous clicks cannot both succeed.
 *  - A successful reset also revokes every refresh token issued before it.
 */
@Service
public class AccountTokenService {
    static final String RESET = "PASSWORD_RESET";
    static final String VERIFY = "EMAIL_VERIFY";
    static final int RESET_MINUTES = 30;
    static final int VERIFY_MINUTES = 24 * 60;
    static final int MAX_LINKS_PER_HOUR = 3;
    private static final Logger log = LoggerFactory.getLogger(AccountTokenService.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final NotificationService notifications;
    private final AuditService audit;
    private final String baseUrl;
    private final boolean logLinks;

    public AccountTokenService(JdbcTemplate jdbc, PasswordEncoder encoder, NotificationService notifications, AuditService audit,
                               @Value("${app.public-base-url:http://localhost:5173}") String baseUrl,
                               @Value("${app.auth.log-links:false}") boolean logLinks) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.notifications = notifications;
        this.audit = audit;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.logLinks = logLinks;
    }

    @Transactional
    public void sendPasswordReset(String email) {
        var u = jdbc.query("SELECT id, full_name, email FROM users WHERE email = ? AND enabled = 1",
                (rs, i) -> new Object[]{rs.getLong("id"), rs.getString("full_name"), rs.getString("email")},
                email.trim().toLowerCase(Locale.ROOT)).stream().findFirst().orElse(null);
        if (u == null) return;                                         // silent: never reveal whether the account exists
        issue(RESET, (Long) u[0], (String) u[1], (String) u[2], RESET_MINUTES, NotificationType.PASSWORD_RESET, "/reset-password");
    }

    @Transactional
    public void sendEmailVerification(long userId) {
        var u = jdbc.query("SELECT full_name, email, email_verified FROM users WHERE id = ? AND enabled = 1",
                (rs, i) -> new Object[]{rs.getString("full_name"), rs.getString("email"), rs.getBoolean("email_verified")}, userId)
                .stream().findFirst().orElse(null);
        if (u == null || (Boolean) u[2]) return;
        issue(VERIFY, userId, (String) u[0], (String) u[1], VERIFY_MINUTES, NotificationType.EMAIL_VERIFY, "/verify-email");
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        Object[] t = redeemable(token, RESET);
        long userId = (Long) t[1];
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("UPDATE users SET password_hash = ?, tokens_valid_after = ?, updated_at = ? WHERE id = ?",
                encoder.encode(newPassword), now, now, userId);
        jdbc.update("UPDATE auth_tokens SET used_at = ? WHERE user_id = ? AND purpose = 'PASSWORD_RESET' AND used_at IS NULL", now, userId);
        audit.log(userId, "PASSWORD_RESET", "USER", String.valueOf(userId), null);
    }

    @Transactional
    public void verifyEmail(String token) {
        Object[] t = redeemable(token, VERIFY);
        long userId = (Long) t[1];
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        jdbc.update("UPDATE users SET email_verified = 1, updated_at = ? WHERE id = ?", now, userId);
        jdbc.update("UPDATE auth_tokens SET used_at = ? WHERE user_id = ? AND purpose = 'EMAIL_VERIFY' AND used_at IS NULL", now, userId);
    }

    /** Locks the token row; throws the same generic error for unknown, used, superseded and expired tokens. */
    private Object[] redeemable(String token, String purpose) {
        ApiException invalid = new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN", "This link is invalid or has expired. Please request a new one.");
        if (token == null || token.length() < 20 || token.length() > 100) throw invalid;
        Object[] row = jdbc.query("SELECT id, user_id, expires_at, used_at FROM auth_tokens WHERE token_hash = ? AND purpose = ? FOR UPDATE",
                (rs, i) -> new Object[]{rs.getLong("id"), rs.getLong("user_id"), rs.getObject("expires_at", LocalDateTime.class),
                        rs.getObject("used_at", LocalDateTime.class)}, TokenUtil.sha256Hex(token), purpose)
                .stream().findFirst().orElseThrow(() -> invalid);
        if (row[3] != null || !((LocalDateTime) row[2]).isAfter(LocalDateTime.now(ZoneOffset.UTC))) throw invalid;
        return row;
    }

    private void issue(String purpose, long userId, String name, String email, int minutes, NotificationType type, String path) {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        Integer recent = jdbc.queryForObject("SELECT COUNT(*) FROM auth_tokens WHERE user_id = ? AND purpose = ? AND created_at > ?",
                Integer.class, userId, purpose, now.minusHours(1));
        if (recent != null && recent >= MAX_LINKS_PER_HOUR) return;
        jdbc.update("UPDATE auth_tokens SET used_at = ? WHERE user_id = ? AND purpose = ? AND used_at IS NULL", now, userId, purpose);
        String token = TokenUtil.newToken();
        jdbc.update("INSERT INTO auth_tokens (user_id, purpose, token_hash, expires_at, created_at) VALUES (?,?,?,?,?)",
                userId, purpose, TokenUtil.sha256Hex(token), now.plusMinutes(minutes), now);
        long tokenId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        String link = baseUrl + path + "?token=" + token;
        if (logLinks) log.info("[DEV ONLY - never enable in production] {} link for user {}: {}", purpose, userId, link);
        notifications.notifyEmail(type, email, Map.of("name", name, "link", link, "minutes", String.valueOf(minutes)), type.name() + ":" + userId + ":" + tokenId);
    }
}
