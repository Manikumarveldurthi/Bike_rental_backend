package com.business.bikerental.notification;

import com.business.bikerental.common.BusinessSettings;
import com.business.bikerental.notification.NotificationType.*;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import static com.business.bikerental.notification.NotificationType.*;

/**
 * Owner-configurable reminders (settings notify.*). Idempotent: every tick re-selects due bookings, and the UNIQUE
 * dedupe_key makes repeats no-ops, so a restart or a missed tick just catches up. A booking made INSIDE a reminder
 * window (e.g. booked 5h before pickup) does not get the 24h reminder.
 * The return reminder goes to every paid booking whose rental has started, so it does not depend on staff having tapped
 * every status button (shop-pickup customers are often handed the bike without the board being updated).
 */
@Component
public class ReminderJob {
    static final String DELIVERY_DUE = """
            SELECT b.id FROM bookings b
            WHERE b.status = 'CONFIRMED' AND b.fulfilment_status IN ('CONFIRMED','ASSIGNED','OUT_FOR_DELIVERY','FAILED_DELIVERY')
              AND b.start_at > ? AND b.start_at <= ? AND b.created_at < b.start_at - INTERVAL ? HOUR""";
    static final String RETURN_DUE = """
            SELECT b.id FROM bookings b
            WHERE b.status = 'CONFIRMED'
              AND b.fulfilment_status IN ('CONFIRMED','ASSIGNED','OUT_FOR_DELIVERY','DELIVERED','RENTAL_ACTIVE')
              AND b.start_at <= ? AND b.end_at > ? AND b.end_at <= ?""";
    static final String OVERDUE = """
            SELECT b.id FROM bookings b
            WHERE b.status = 'CONFIRMED' AND b.fulfilment_status IN ('DELIVERED','RENTAL_ACTIVE','RETURN_PENDING')
              AND b.end_at <= ?""";

    private final JdbcTemplate jdbc;
    private final BusinessSettings settings;
    private final NotificationService notifications;

    public ReminderJob(JdbcTemplate jdbc, BusinessSettings settings, NotificationService notifications) {
        this.jdbc = jdbc;
        this.settings = settings;
        this.notifications = notifications;
    }

    @Scheduled(fixedDelayString = "${app.notifications.reminder-ms:300000}")
    public void run() {
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        for (int h : settings.getIntList("notify.delivery_reminder_hours", List.of(24, 2))) {
            for (Long id : jdbc.queryForList(DELIVERY_DUE, Long.class, now, now.plusHours(h), h)) {
                notifications.notify(DELIVERY_REMINDER, id, "H" + h);
                notifications.notify(OWNER_DELIVERY_REMINDER, id, "H" + h);
            }
        }
        for (int h : settings.getIntList("notify.return_reminder_hours", List.of(2))) {
            for (Long id : jdbc.queryForList(RETURN_DUE, Long.class, now, now, now.plusHours(h))) {
                notifications.notify(RETURN_REMINDER, id, "H" + h);
                notifications.notify(OWNER_RETURN_REMINDER, id, "H" + h);
            }
        }
        int graceMinutes = settings.getInt("notify.overdue_after_minutes", 30);
        for (Long id : jdbc.queryForList(OVERDUE, Long.class, now.minusMinutes(graceMinutes))) {
            notifications.notify(OVERDUE_RETURN, id, "once");
            notifications.notify(OWNER_OVERDUE, id, "once");
        }
    }
}
