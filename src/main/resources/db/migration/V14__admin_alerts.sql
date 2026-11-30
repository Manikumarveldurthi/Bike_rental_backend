-- V14: owner/admin alerts shown (and rung) in the admin panel. One row per owner-facing event; acknowledging on any device
-- clears it for every device. dedupe_key makes a replayed event (retry, job re-run) produce ONE alert.
CREATE TABLE admin_alerts (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  dedupe_key      VARCHAR(120) NOT NULL,
  type            VARCHAR(40)  NOT NULL,                     -- NotificationType name, e.g. NEW_BOOKING
  priority        VARCHAR(8)   NOT NULL,                     -- HIGH = rings until acknowledged, NORMAL = one chime
  title           VARCHAR(120) NOT NULL,
  body            VARCHAR(400) NOT NULL,
  booking_id      BIGINT       NULL,
  reference       VARCHAR(16)  NULL,
  created_at      DATETIME(6)  NOT NULL,                     -- UTC, written by the application
  acknowledged_at DATETIME(6)  NULL,
  acknowledged_by BIGINT       NULL,
  CONSTRAINT uq_admin_alerts_dedupe UNIQUE (dedupe_key),
  INDEX idx_admin_alerts_pending (acknowledged_at, id),
  INDEX idx_admin_alerts_booking (booking_id),
  CONSTRAINT chk_admin_alerts_priority CHECK (priority IN ('HIGH','NORMAL'))
) ENGINE=InnoDB;
