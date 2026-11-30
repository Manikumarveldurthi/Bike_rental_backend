-- V12: 6-digit mobile verification codes (users.phone_verified already exists since V1).
CREATE TABLE phone_otps (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id     BIGINT      NOT NULL,
  phone       VARCHAR(15) NOT NULL,
  salt        CHAR(32)    NOT NULL,
  code_hash   CHAR(64)    NOT NULL,                  -- the code itself is never stored here
  attempts    INT         NOT NULL DEFAULT 0,        -- wrong guesses; the code locks at 5
  expires_at  DATETIME(6) NOT NULL,
  consumed_at DATETIME(6) NULL,                      -- set when used, or when a newer code replaces it
  created_at  DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_phone_otps_user (user_id, id),
  CONSTRAINT fk_phone_otps_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB;

INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('booking.require_verified_phone', 'false',
   'true = a customer must verify their mobile number with a 6-digit code before they can book');
