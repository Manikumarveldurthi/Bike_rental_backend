-- V11: coupons. The discount is applied by the server (PricingService) and saved on the booking (bookings.discount_amount);
-- the browser never sends an amount, only a code.
CREATE TABLE coupons (
  id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
  code               VARCHAR(20)   NOT NULL,                 -- stored UPPERCASE
  description        VARCHAR(200)  NULL,
  discount_type      VARCHAR(10)   NOT NULL,                 -- PERCENT | FLAT
  discount_value     DECIMAL(10,2) NOT NULL,                 -- percent (1-100) or rupees
  max_discount       DECIMAL(10,2) NULL,                     -- cap for PERCENT coupons
  min_subtotal       DECIMAL(10,2) NOT NULL DEFAULT 0,       -- rental + delivery must be at least this (before tax, deposit excluded)
  starts_at          DATETIME(6)   NULL,                     -- UTC, inclusive
  ends_at            DATETIME(6)   NULL,                     -- UTC, exclusive
  usage_limit        INT           NULL,                     -- total redemptions across all customers (NULL = unlimited)
  per_user_limit     INT           NOT NULL DEFAULT 1,
  first_booking_only TINYINT(1)    NOT NULL DEFAULT 0,
  active             TINYINT(1)    NOT NULL DEFAULT 1,
  created_at         DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_coupons_code UNIQUE (code),
  CONSTRAINT chk_coupons_type  CHECK (discount_type IN ('PERCENT','FLAT')),
  CONSTRAINT chk_coupons_value CHECK (discount_value > 0)
) ENGINE=InnoDB;

CREATE TABLE coupon_redemptions (
  id              BIGINT AUTO_INCREMENT PRIMARY KEY,
  coupon_id       BIGINT        NOT NULL,
  user_id         BIGINT        NOT NULL,
  booking_id      BIGINT        NOT NULL,
  discount_amount DECIMAL(10,2) NOT NULL,
  created_at      DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_redemptions_booking UNIQUE (booking_id),     -- a booking uses at most one coupon
  INDEX idx_redemptions_coupon (coupon_id),
  INDEX idx_redemptions_user (user_id, coupon_id),
  CONSTRAINT fk_redemptions_coupon  FOREIGN KEY (coupon_id)  REFERENCES coupons(id),
  CONSTRAINT fk_redemptions_user    FOREIGN KEY (user_id)    REFERENCES users(id),
  CONSTRAINT fk_redemptions_booking FOREIGN KEY (booking_id) REFERENCES bookings(id)
) ENGINE=InnoDB;
