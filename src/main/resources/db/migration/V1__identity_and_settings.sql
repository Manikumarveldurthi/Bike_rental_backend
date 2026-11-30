-- V1: identity, roles, business settings, audit log.
-- Domain tables (bikes, bookings, payments, ...) arrive in Phase 4 migrations.

CREATE TABLE roles (
  id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(30) NOT NULL UNIQUE
) ENGINE=InnoDB;

CREATE TABLE users (
  id             BIGINT AUTO_INCREMENT PRIMARY KEY,
  email          VARCHAR(190) NOT NULL,
  phone          VARCHAR(15)  NOT NULL,
  full_name      VARCHAR(120) NOT NULL,
  password_hash  VARCHAR(100) NOT NULL,
  enabled        TINYINT(1)   NOT NULL DEFAULT 1,
  email_verified TINYINT(1)   NOT NULL DEFAULT 0,
  phone_verified TINYINT(1)   NOT NULL DEFAULT 0,
  created_at     DATETIME(6)  NOT NULL,
  updated_at     DATETIME(6)  NOT NULL,
  CONSTRAINT uq_users_email UNIQUE (email),
  CONSTRAINT uq_users_phone UNIQUE (phone)
) ENGINE=InnoDB;

CREATE TABLE user_roles (
  user_id BIGINT NOT NULL,
  role_id BIGINT NOT NULL,
  PRIMARY KEY (user_id, role_id),
  CONSTRAINT fk_user_roles_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
  CONSTRAINT fk_user_roles_role FOREIGN KEY (role_id) REFERENCES roles(id)
) ENGINE=InnoDB;

CREATE TABLE business_settings (
  setting_key   VARCHAR(100) PRIMARY KEY,
  setting_value TEXT         NOT NULL,
  description   VARCHAR(255) NULL,
  updated_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_by    BIGINT       NULL,
  CONSTRAINT fk_settings_user FOREIGN KEY (updated_by) REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE audit_logs (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  actor_user_id BIGINT       NULL,
  action        VARCHAR(80)  NOT NULL,
  entity_type   VARCHAR(60)  NOT NULL,
  entity_id     VARCHAR(60)  NULL,
  details       JSON         NULL,
  ip_address    VARCHAR(45)  NULL,
  created_at    DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_audit_entity (entity_type, entity_id),
  INDEX idx_audit_actor_time (actor_user_id, created_at),
  CONSTRAINT fk_audit_user FOREIGN KEY (actor_user_id) REFERENCES users(id)
) ENGINE=InnoDB;

INSERT INTO roles (name) VALUES ('CUSTOMER'), ('STAFF'), ('ADMIN');

-- Placeholders only. Owner-specific policies (cancellation tiers, deposit, hours,
-- min/max duration, advance %) are deliberately NOT seeded: the owner must set them.
INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('business.city',            'Pondicherry',   'Active service city (configurable for expansion)'),
  ('business.timezone',        'Asia/Kolkata',  'Display timezone; storage is always UTC'),
  ('business.currency',        'INR',           'ISO currency code'),
  ('booking.hold_ttl_minutes', '15',            'Temporary reservation hold expiry'),
  ('booking.buffer_minutes',   '60',            'Turnaround buffer before/after each rental (placeholder)');
