-- V3: bookings + status history. Payments/refunds/delivery tables follow with their modules.
CREATE TABLE bookings (
  id                    BIGINT AUTO_INCREMENT PRIMARY KEY,
  reference             VARCHAR(16)   NOT NULL,
  user_id               BIGINT        NOT NULL,
  bike_id               BIGINT        NOT NULL,
  model_id              BIGINT        NOT NULL,
  hold_id               BIGINT        NOT NULL,
  start_at              DATETIME(6)   NOT NULL,   -- UTC
  end_at                DATETIME(6)   NOT NULL,   -- UTC, exclusive
  status                VARCHAR(20)   NOT NULL,   -- PENDING_PAYMENT | CONFIRMED | CANCELLED | REJECTED | COMPLETED
  fulfilment_status     VARCHAR(20)   NOT NULL DEFAULT 'PENDING',
  billed_days           INT           NOT NULL,
  rental_amount         DECIMAL(10,2) NOT NULL,
  delivery_amount       DECIMAL(10,2) NOT NULL,
  discount_amount       DECIMAL(10,2) NOT NULL,
  tax_amount            DECIMAL(10,2) NOT NULL,
  deposit_amount        DECIMAL(10,2) NOT NULL,
  total_amount          DECIMAL(10,2) NOT NULL,
  advance_amount        DECIMAL(10,2) NOT NULL,
  balance_amount        DECIMAL(10,2) NOT NULL,
  customer_name         VARCHAR(120)  NOT NULL,
  customer_phone        VARCHAR(15)   NOT NULL,
  customer_email        VARCHAR(190)  NOT NULL,
  delivery_requested    TINYINT(1)    NOT NULL,
  delivery_address      VARCHAR(500)  NULL,
  delivery_lat          DECIMAL(10,7) NULL,
  delivery_lng          DECIMAL(10,7) NULL,
  delivery_instructions VARCHAR(500)  NULL,
  idempotency_key       VARCHAR(64)   NOT NULL,
  payment_due_by        DATETIME(6)   NOT NULL,
  created_at            DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at            DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_bookings_reference UNIQUE (reference),
  CONSTRAINT uq_bookings_hold UNIQUE (hold_id),
  CONSTRAINT uq_bookings_user_key UNIQUE (user_id, idempotency_key),
  INDEX idx_bookings_user_created (user_id, created_at),
  INDEX idx_bookings_status_start (status, start_at),
  INDEX idx_bookings_bike_time (bike_id, start_at, end_at),
  CONSTRAINT fk_bookings_user  FOREIGN KEY (user_id)  REFERENCES users(id),
  CONSTRAINT fk_bookings_bike  FOREIGN KEY (bike_id)  REFERENCES bikes(id),
  CONSTRAINT fk_bookings_model FOREIGN KEY (model_id) REFERENCES bike_models(id),
  CONSTRAINT fk_bookings_hold  FOREIGN KEY (hold_id)  REFERENCES booking_holds(id)
) ENGINE=InnoDB;

CREATE TABLE booking_status_history (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_id  BIGINT       NOT NULL,
  from_status VARCHAR(20)  NULL,
  to_status   VARCHAR(20)  NOT NULL,
  changed_by  BIGINT       NULL,
  note        VARCHAR(255) NULL,
  created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_bsh_booking (booking_id, created_at),
  CONSTRAINT fk_bsh_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
  CONSTRAINT fk_bsh_user    FOREIGN KEY (changed_by) REFERENCES users(id)
) ENGINE=InnoDB;

-- Owner-editable pricing/payment rules. Defaults are neutral (no delivery fee, no tax, full prepayment);
-- the owner must set real values. Cancellation tiers are intentionally NOT seeded.
INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('pricing.delivery_charge',      '0',   'Flat delivery charge in INR (owner to set)'),
  ('pricing.tax_percent',          '0',   'GST % applied to rental + delivery (owner to set)'),
  ('payment.advance_percent',      '100', '% of total payable collected online at booking'),
  ('booking.payment_window_minutes','20', 'Minutes a customer has to pay once a booking is created');
