package com.business.bikerental.auth;

import com.business.bikerental.auth.AuthDtos.UserSummary;
import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.common.exception.ApiException;
import com.business.bikerental.notification.NotificationService;
import com.business.bikerental.notification.NotificationType;
import com.business.bikerental.user.UserRepository;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Mobile-number verification with a 6-digit code sent by WhatsApp.
 * Limits: a new code at most once per 60 s and 5 per hour; a code lives 10 minutes, is single-use, and locks after 5 wrong guesses.
 * A newer code replaces the older one. All timing uses the database clock, so there is no time-zone mismatch to get wrong.
 */
@Service
public class PhoneOtpService {
    private static final Logger log = LoggerFactory.getLogger(PhoneOtpService.class);
    static final int TTL_MINUTES = 10, MAX_ATTEMPTS = 5, COOLDOWN_SECONDS = 60, MAX_PER_HOUR = 5;

    /** channels: where the code was sent (WHATSAPP and/or EMAIL); emailHint is the masked address when e-mail is used. */
    public record SendResult(int resendAfterSeconds, int expiresInMinutes, List<String> channels, String emailHint) {}
    private enum Outcome { OK, WRONG, EXPIRED, LOCKED, NONE }
    private record Result(Outcome outcome, int attemptsLeft) {}

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final UserRepository users;
    private final BusinessSettings settings;
    private final TransactionTemplate tx;
    private final boolean logCodes;
    private final SecureRandom random = new SecureRandom();

    public PhoneOtpService(JdbcTemplate jdbc, NotificationService notifications, UserRepository users, BusinessSettings settings, PlatformTransactionManager txManager,
                           @Value("${app.auth.log-links:false}") boolean logCodes) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.users = users;
        this.settings = settings;
        this.tx = new TransactionTemplate(txManager);
        this.logCodes = logCodes;
    }

    public SendResult send(Long userId) {
        return tx.execute(st -> {
            var u = jdbc.query("SELECT phone, phone_verified, email FROM users WHERE id = ? FOR UPDATE",       // lock: two taps cannot both pass the limits
                    (rs, i) -> new Object[]{rs.getString(1), rs.getBoolean(2), rs.getString(3)}, userId).stream().findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Account not found"));
            if ((boolean) u[1]) throw new ApiException(HttpStatus.CONFLICT, "ALREADY_VERIFIED", "Your mobile number is already verified");

            Long since = jdbc.queryForObject("SELECT TIMESTAMPDIFF(SECOND, MAX(created_at), NOW(6)) FROM phone_otps WHERE user_id = ?", Long.class, userId);
            if (since != null && since < COOLDOWN_SECONDS) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_TOO_SOON", "Please wait " + (COOLDOWN_SECONDS - since) + " seconds before asking for another code");
            }
            Long lastHour = jdbc.queryForObject("SELECT COUNT(*) FROM phone_otps WHERE user_id = ? AND created_at > NOW(6) - INTERVAL 1 HOUR", Long.class, userId);
            if (lastHour != null && lastHour >= MAX_PER_HOUR) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "OTP_LIMIT", "Too many codes requested. Please try again in an hour");
            }

            jdbc.update("UPDATE phone_otps SET consumed_at = NOW(6) WHERE user_id = ? AND consumed_at IS NULL", userId);   // only the newest code works
            String phone = (String) u[0];
            String code = OtpCodes.newCode(random), salt = OtpCodes.newSalt(random);
            jdbc.update("INSERT INTO phone_otps (user_id, phone, salt, code_hash, expires_at) VALUES (?,?,?,?, DATE_ADD(NOW(6), INTERVAL ? MINUTE))",
                    userId, phone, salt, OtpCodes.hash(salt, code), TTL_MINUTES);
            long otpId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            Map<String, String> vars = Map.of("code", code, "minutes", String.valueOf(TTL_MINUTES));
            String mode = String.valueOf(settings.get("otp.delivery")).trim().toUpperCase();      // WHATSAPP | EMAIL | BOTH (unknown/missing -> BOTH)
            List<String> channels = new ArrayList<>();
            String emailHint = null;
            if (!mode.equals("EMAIL")) {
                notifications.notifyWhatsapp(NotificationType.PHONE_OTP, "91" + phone, vars, "PHONE_OTP:" + otpId);
                channels.add("WHATSAPP");
            }
            if (!mode.equals("WHATSAPP") && u[2] != null) {
                notifications.notifyEmail(NotificationType.PHONE_OTP, (String) u[2], vars, "PHONE_OTP-EMAIL:" + otpId);
                channels.add("EMAIL");
                emailHint = OtpCodes.maskEmail((String) u[2]);
            }
            if (logCodes) log.info("[DEV ONLY - never enable in production] phone OTP for user {}: {}", userId, code);
            return new SendResult(COOLDOWN_SECONDS, TTL_MINUTES, channels, emailHint);
        });
    }

    public UserSummary verify(Long userId, String code) {
        if (!OtpCodes.isWellFormed(code)) throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_WRONG", "Enter the 6-digit code");
        // The wrong-guess counter must be SAVED even though we then report an error, so errors are thrown after the transaction commits.
        Result r = tx.execute(st -> {
            var row = jdbc.query("""
                    SELECT id, salt, code_hash, attempts, expires_at > NOW(6) AS live FROM phone_otps
                    WHERE user_id = ? AND consumed_at IS NULL ORDER BY id DESC LIMIT 1 FOR UPDATE""",
                    (rs, i) -> new Object[]{rs.getLong(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getBoolean(5)}, userId)
                    .stream().findFirst().orElse(null);
            if (row == null) return new Result(Outcome.NONE, 0);
            long id = (long) row[0];
            int attempts = (int) row[3];
            if (!(boolean) row[4]) return new Result(Outcome.EXPIRED, 0);
            if (attempts >= MAX_ATTEMPTS) return new Result(Outcome.LOCKED, 0);
            if (OtpCodes.matches((String) row[1], code, (String) row[2])) {
                jdbc.update("UPDATE phone_otps SET consumed_at = NOW(6) WHERE id = ?", id);
                jdbc.update("UPDATE users SET phone_verified = 1 WHERE id = ?", userId);
                return new Result(Outcome.OK, 0);
            }
            jdbc.update("UPDATE phone_otps SET attempts = attempts + 1 WHERE id = ?", id);
            int left = MAX_ATTEMPTS - attempts - 1;
            return new Result(left <= 0 ? Outcome.LOCKED : Outcome.WRONG, left);
        });
        switch (r.outcome()) {
            case NONE -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_INVALID", "No active code. Please request a new one");
            case EXPIRED -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_EXPIRED", "This code has expired. Please request a new one");
            case LOCKED -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_LOCKED", "Too many wrong attempts. Please request a new code");
            case WRONG -> throw new ApiException(HttpStatus.BAD_REQUEST, "OTP_WRONG", "That code is not correct. " + r.attemptsLeft() + (r.attemptsLeft() == 1 ? " attempt" : " attempts") + " left");
            default -> { }
        }
        return UserSummary.from(users.findById(userId).orElseThrow());
    }
}
