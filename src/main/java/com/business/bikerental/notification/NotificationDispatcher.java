package com.business.bikerental.notification;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Worker for the notification queue. Safe to run on many backend instances at once:
 *  - claim = SELECT ... FOR UPDATE SKIP LOCKED + a short lease (locked_until), committed BEFORE any network call;
 *  - a crashed worker's rows become claimable again when the lease expires;
 *  - failures retry with exponential backoff (2,4,8,16 min) up to MAX_ATTEMPTS, then DEAD (visible to the owner, retryable).
 * Rows for channels without credentials are never claimed, so nothing is lost while credentials are missing.
 */
@Component
public class NotificationDispatcher {
    static final int MAX_ATTEMPTS = 5;
    private static final int BATCH = 20;
    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private record Claimed(long id, String channel, String recipient, String template, String payload, int attempts) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final List<NotificationChannel> channels;
    private final TransactionTemplate tx;

    public NotificationDispatcher(JdbcTemplate jdbc, ObjectMapper mapper, List<NotificationChannel> channels, PlatformTransactionManager tm) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.channels = channels;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(fixedDelayString = "${app.notifications.poll-ms:5000}")
    public void dispatch() {
        List<NotificationChannel> ready = channels.stream().filter(NotificationChannel::configured).toList();
        if (ready.isEmpty()) return;
        for (Claimed c : claim(ready.stream().map(NotificationChannel::name).toList())) {
            NotificationChannel ch = ready.stream().filter(x -> x.name().equals(c.channel())).findFirst().orElseThrow();
            try {
                NotificationType type = NotificationType.valueOf(c.template());
                Map<String, String> vars = mapper.readValue(c.payload(), new TypeReference<>() {});
                String providerId = ch.send(c.recipient(), type, vars);
                jdbc.update("UPDATE notification_logs SET status = 'SENT', sent_at = ?, provider_message_id = ?, locked_until = NULL, last_error = NULL, payload = IF(template IN ('PASSWORD_RESET','EMAIL_VERIFY','PHONE_OTP'), JSON_OBJECT('scrubbed', TRUE), payload) WHERE id = ?",
                        LocalDateTime.now(ZoneOffset.UTC), providerId, c.id());
            } catch (NotificationChannel.PermanentFailure e) {
                dead(c, e.getMessage());
            } catch (Exception e) {
                retryOrDead(c, e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }

    /** Claims due rows for the given channels and leases them for 2 minutes. Public for tests. */
    public List<Claimed> claim(List<String> channelNames) {
        return tx.execute(st -> {
            LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
            String in = channelNames.stream().map(x -> "?").collect(Collectors.joining(","));
            List<Object> args = new ArrayList<>(List.of(now, now));
            args.addAll(channelNames);
            args.add(BATCH);
            List<Claimed> rows = jdbc.query("""
                    SELECT id, channel, recipient, template, payload, attempts FROM notification_logs
                    WHERE status = 'PENDING' AND next_attempt_at <= ? AND (locked_until IS NULL OR locked_until <= ?)
                      AND channel IN (""" + in + ") ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED",
                    (rs, i) -> new Claimed(rs.getLong("id"), rs.getString("channel"), rs.getString("recipient"),
                            rs.getString("template"), rs.getString("payload"), rs.getInt("attempts")), args.toArray());
            for (Claimed c : rows) {
                jdbc.update("UPDATE notification_logs SET locked_until = ?, attempts = attempts + 1 WHERE id = ?", now.plusMinutes(2), c.id());
            }
            return rows;
        });
    }

    private void retryOrDead(Claimed c, String error) {
        int attempts = c.attempts() + 1;
        log.warn("Notification {} attempt {} failed: {}", c.id(), attempts, error);
        if (attempts >= MAX_ATTEMPTS) { dead(c, error); return; }
        jdbc.update("UPDATE notification_logs SET locked_until = NULL, next_attempt_at = ?, last_error = ? WHERE id = ?",
                LocalDateTime.now(ZoneOffset.UTC).plusMinutes(1L << attempts), trim(error), c.id());
    }

    private void dead(Claimed c, String error) {
        log.error("Notification {} permanently failed: {}", c.id(), error);
        jdbc.update("UPDATE notification_logs SET status = 'DEAD', locked_until = NULL, last_error = ? WHERE id = ?", trim(error), c.id());
    }

    private static String trim(String s) { return s == null ? null : s.substring(0, Math.min(500, s.length())); }
}
