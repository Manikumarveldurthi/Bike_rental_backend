-- V9: cancellation of paid bookings + refunds.
-- Paid-booking cancellation by customers stays OFF until the owner turns it on (Admin -> Settings),
-- because the refund percentages are a business decision. The tier values below are only a PLACEHOLDER.
ALTER TABLE bookings
  ADD COLUMN cancelled_at  DATETIME(6)  NULL,
  ADD COLUMN cancelled_by  BIGINT       NULL,
  ADD COLUMN cancel_reason VARCHAR(255) NULL;

ALTER TABLE refunds
  ADD COLUMN booking_id BIGINT       NULL,
  ADD COLUMN percent    INT          NULL,
  ADD COLUMN attempts   INT          NOT NULL DEFAULT 0,
  ADD COLUMN last_error VARCHAR(500) NULL,
  ADD COLUMN updated_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  -- One refund per payment: a double click, a retry or two admins can never refund the same payment twice.
  ADD CONSTRAINT uq_refunds_payment UNIQUE (payment_id),
  ADD INDEX idx_refunds_status (status, updated_at),
  ADD INDEX idx_refunds_booking (booking_id);
-- refunds.status: REQUESTED -> PROCESSING -> PROCESSED | FAILED

INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('cancel.paid_online_enabled', 'false',
   'true = customers may cancel a paid booking themselves and get the refund below. false = they must contact support'),
  ('cancel.refund_tiers', '48:100,24:50,0:0',
   'hoursBeforePickup:refundPercent, highest first. 48:100,24:50,0:0 = 100% if 48h+ before pickup, 50% if 24h+, otherwise 0%');
