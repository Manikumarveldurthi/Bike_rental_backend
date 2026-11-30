-- V10: customer reviews (one per completed rental) and saved bikes.
CREATE TABLE reviews (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_id BIGINT        NOT NULL,
  user_id    BIGINT        NOT NULL,
  model_id   BIGINT        NOT NULL,
  rating     TINYINT       NOT NULL,
  comment    VARCHAR(1000) NULL,
  status     VARCHAR(10)   NOT NULL DEFAULT 'PUBLISHED',      -- PUBLISHED | HIDDEN (owner moderation)
  created_at DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at DATETIME(6)   NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_reviews_booking UNIQUE (booking_id),           -- one review per rental, enforced by the database
  CONSTRAINT chk_reviews_rating CHECK (rating BETWEEN 1 AND 5),
  INDEX idx_reviews_model (model_id, status, id),
  INDEX idx_reviews_user (user_id),
  CONSTRAINT fk_reviews_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
  CONSTRAINT fk_reviews_user    FOREIGN KEY (user_id)    REFERENCES users(id),
  CONSTRAINT fk_reviews_model   FOREIGN KEY (model_id)   REFERENCES bike_models(id)
) ENGINE=InnoDB;

CREATE TABLE wishlists (
  user_id    BIGINT      NOT NULL,
  model_id   BIGINT      NOT NULL,
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  PRIMARY KEY (user_id, model_id),
  CONSTRAINT fk_wishlists_user  FOREIGN KEY (user_id)  REFERENCES users(id),
  CONSTRAINT fk_wishlists_model FOREIGN KEY (model_id) REFERENCES bike_models(id)
) ENGINE=InnoDB;
