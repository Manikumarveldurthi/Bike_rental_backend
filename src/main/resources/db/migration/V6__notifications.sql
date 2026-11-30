-- V6: notification queue (transactional outbox) + log. One row per (event, recipient, channel).
CREATE TABLE notification_logs (
  id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
  dedupe_key          VARCHAR(120) NOT NULL,      -- TYPE:bookingId:variant:channel => the same event can never queue twice
  channel             VARCHAR(10)  NOT NULL,      -- WHATSAPP | EMAIL
  recipient           VARCHAR(190) NOT NULL,
  template            VARCHAR(40)  NOT NULL,      -- NotificationType name
  payload             JSON         NOT NULL,      -- template variables; text is rendered at send time
  booking_id          BIGINT       NULL,
  status              VARCHAR(10)  NOT NULL DEFAULT 'PENDING',   -- PENDING | SENT | DEAD
  attempts            INT          NOT NULL DEFAULT 0,
  next_attempt_at     DATETIME(6)  NOT NULL,
  locked_until        DATETIME(6)  NULL,          -- lease: a crashed worker's rows become claimable again
  provider_message_id VARCHAR(100) NULL,
  last_error          VARCHAR(500) NULL,
  created_at          DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  sent_at             DATETIME(6)  NULL,
  CONSTRAINT uq_notification_dedupe UNIQUE (dedupe_key),
  INDEX idx_notification_due (status, next_attempt_at),
  INDEX idx_notification_booking (booking_id),
  CONSTRAINT fk_notification_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
) ENGINE=InnoDB;

-- Reminder timings are owner-editable. Defaults follow the examples in the brief; change them in Settings.
-- Owner contact (owner.whatsapp_number, owner.email) is intentionally NOT seeded: owner alerts stay off until set.
INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('notify.delivery_reminder_hours', '24,2', 'Hours before pickup/delivery to remind customer and owner (comma separated)'),
  ('notify.return_reminder_hours',   '2',    'Hours before return to remind customer and owner (comma separated)'),
  ('notify.overdue_after_minutes',   '30',   'Minutes after return time before an overdue alert is sent');
