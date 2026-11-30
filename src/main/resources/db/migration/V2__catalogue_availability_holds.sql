-- V2: catalogue, physical bikes, blocks, temporary holds and the occupancy backstop.
-- bookings/payments/delivery tables follow in V3+.

CREATE TABLE bike_categories (
  id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(60) NOT NULL,
  slug VARCHAR(60) NOT NULL,
  CONSTRAINT uq_bike_categories_slug UNIQUE (slug)
) ENGINE=InnoDB;

CREATE TABLE bike_models (
  id               BIGINT AUTO_INCREMENT PRIMARY KEY,
  category_id      BIGINT        NOT NULL,
  name             VARCHAR(120)  NOT NULL,
  brand            VARCHAR(60)   NOT NULL,
  engine_cc        INT           NOT NULL,
  transmission     VARCHAR(20)   NOT NULL,
  fuel_type        VARCHAR(20)   NOT NULL DEFAULT 'PETROL',
  mileage_kmpl     DECIMAL(5,1)  NULL,
  description      TEXT          NULL,
  -- Interim flat daily price; replaced by rental_pricing (hourly/weekend/seasonal) once the owner defines the model.
  price_per_day    DECIMAL(10,2) NOT NULL,
  security_deposit DECIMAL(10,2) NOT NULL DEFAULT 0,
  active           TINYINT(1)    NOT NULL DEFAULT 1,
  created_at       DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_models_active_category (active, category_id),
  CONSTRAINT fk_models_category FOREIGN KEY (category_id) REFERENCES bike_categories(id)
) ENGINE=InnoDB;

CREATE TABLE bike_images (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  model_id   BIGINT       NOT NULL,
  url        VARCHAR(500) NOT NULL,
  sort_order INT          NOT NULL DEFAULT 0,
  is_primary TINYINT(1)   NOT NULL DEFAULT 0,
  INDEX idx_images_model (model_id, is_primary, sort_order),
  CONSTRAINT fk_images_model FOREIGN KEY (model_id) REFERENCES bike_models(id) ON DELETE CASCADE
) ENGINE=InnoDB;

CREATE TABLE bikes (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  model_id        BIGINT      NOT NULL,
  registration_no VARCHAR(20) NOT NULL,
  status          VARCHAR(15) NOT NULL DEFAULT 'ACTIVE',   -- ACTIVE | MAINTENANCE | RETIRED
  created_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_bikes_registration UNIQUE (registration_no),
  INDEX idx_bikes_model_status (model_id, status),
  CONSTRAINT fk_bikes_model FOREIGN KEY (model_id) REFERENCES bike_models(id)
) ENGINE=InnoDB;

-- Manual blocks and maintenance windows (materialised into bike_occupancy by the admin module).
CREATE TABLE bike_blocks (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  bike_id    BIGINT       NOT NULL,
  start_at   DATETIME(6)  NOT NULL,
  end_at     DATETIME(6)  NOT NULL,
  reason     VARCHAR(255) NULL,
  created_by BIGINT       NULL,
  INDEX idx_blocks_bike_time (bike_id, start_at, end_at),
  CONSTRAINT fk_blocks_bike FOREIGN KEY (bike_id) REFERENCES bikes(id),
  CONSTRAINT fk_blocks_user FOREIGN KEY (created_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE booking_holds (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  bike_id         BIGINT      NOT NULL,
  model_id        BIGINT      NOT NULL,
  user_id         BIGINT      NOT NULL,
  start_at        DATETIME(6) NOT NULL,   -- UTC
  end_at          DATETIME(6) NOT NULL,   -- UTC, exclusive
  expires_at      DATETIME(6) NOT NULL,
  status          VARCHAR(15) NOT NULL DEFAULT 'ACTIVE',  -- ACTIVE | EXPIRED | CONVERTED | RELEASED
  idempotency_key VARCHAR(64) NOT NULL,
  created_at      DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_holds_user_key UNIQUE (user_id, idempotency_key),
  INDEX idx_holds_expiry (status, expires_at),
  CONSTRAINT fk_holds_bike  FOREIGN KEY (bike_id)  REFERENCES bikes(id),
  CONSTRAINT fk_holds_model FOREIGN KEY (model_id) REFERENCES bike_models(id),
  CONSTRAINT fk_holds_user  FOREIGN KEY (user_id)  REFERENCES users(id)
) ENGINE=InnoDB;

-- DB-enforced no-overlap guarantee: one row per bike per occupied hour slot.
-- MySQL has no exclusion constraints, so the PRIMARY KEY is the last line of defence against double booking.
CREATE TABLE bike_occupancy (
  bike_id     BIGINT      NOT NULL,
  slot_start  DATETIME    NOT NULL,         -- UTC, hour-aligned
  source_type VARCHAR(10) NOT NULL,         -- HOLD | BOOKING | BLOCK
  source_id   BIGINT      NOT NULL,
  expires_at  DATETIME(6) NULL,             -- set for HOLD rows only
  PRIMARY KEY (bike_id, slot_start),
  INDEX idx_occupancy_source (source_type, source_id),
  INDEX idx_occupancy_expiry (expires_at),
  CONSTRAINT fk_occupancy_bike FOREIGN KEY (bike_id) REFERENCES bikes(id)
) ENGINE=InnoDB;
