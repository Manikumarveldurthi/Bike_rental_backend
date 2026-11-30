-- V8: one-time links (password reset, email verification) + the ability to revoke old sessions.
-- Only a SHA-256 of each token is stored, so a database leak cannot be used to reset anyone's password.
CREATE TABLE auth_tokens (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id    BIGINT      NOT NULL,
  purpose    VARCHAR(20) NOT NULL,                 -- PASSWORD_RESET | EMAIL_VERIFY
  token_hash CHAR(64)    NOT NULL,
  expires_at DATETIME(6) NOT NULL,
  used_at    DATETIME(6) NULL,                     -- set when redeemed OR superseded by a newer link
  created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  CONSTRAINT uq_auth_tokens_hash UNIQUE (token_hash),
  INDEX idx_auth_tokens_user (user_id, purpose, created_at),
  CONSTRAINT fk_auth_tokens_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Refresh tokens issued before this moment are rejected (set on password change/reset => "log out everywhere").
ALTER TABLE users ADD COLUMN tokens_valid_after DATETIME(6) NULL;
