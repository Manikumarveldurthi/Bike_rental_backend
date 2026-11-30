-- V4: payments, webhook event log, refunds (schema only; refund logic waits for the owner's policy).
CREATE TABLE payments (
  id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_id           BIGINT        NOT NULL,
  razorpay_order_id    VARCHAR(40)   NOT NULL,
  razorpay_payment_id  VARCHAR(40)   NULL,
  amount               DECIMAL(10,2) NOT NULL,
  currency             CHAR(3)       NOT NULL DEFAULT 'INR',
  status               VARCHAR(20)   NOT NULL DEFAULT 'CREATED',  -- CREATED | CAPTURED | FAILED | REFUND_REQUIRED | REFUNDED
  created_at           DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  captured_at          DATETIME(6)   NULL,
  CONSTRAINT uq_payments_order   UNIQUE (razorpay_order_id),
  CONSTRAINT uq_payments_payment UNIQUE (razorpay_payment_id),   -- same gateway payment can never confirm twice
  INDEX idx_payments_booking (booking_id, status),
  CONSTRAINT fk_payments_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
) ENGINE=InnoDB;

CREATE TABLE payment_events (
  event_id    VARCHAR(80)  PRIMARY KEY,
  event_type  VARCHAR(60)  NOT NULL,
  received_at DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
) ENGINE=InnoDB;

CREATE TABLE refunds (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  payment_id         BIGINT        NOT NULL,
  amount             DECIMAL(10,2) NOT NULL,
  status             VARCHAR(20)   NOT NULL DEFAULT 'REQUESTED',
  razorpay_refund_id VARCHAR(40)   NULL,
  reason             VARCHAR(255)  NULL,
  created_by         BIGINT        NULL,
  created_at         DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_refunds_rzp UNIQUE (razorpay_refund_id),
  CONSTRAINT fk_refunds_payment FOREIGN KEY (payment_id) REFERENCES payments(id),
  CONSTRAINT fk_refunds_user FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;
