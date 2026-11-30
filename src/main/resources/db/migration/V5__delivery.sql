-- V5: delivery assignment + audit trail of fulfilment status changes.
-- Staff accounts are users with the STAFF role (deactivate via users.enabled); no separate table needed.
CREATE TABLE delivery_assignments (
  booking_id    BIGINT      PRIMARY KEY,
  staff_user_id BIGINT      NOT NULL,
  assigned_by   BIGINT      NULL,
  assigned_at   DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_assign_staff (staff_user_id),
  CONSTRAINT fk_assign_booking FOREIGN KEY (booking_id)    REFERENCES bookings(id),
  CONSTRAINT fk_assign_staff   FOREIGN KEY (staff_user_id) REFERENCES users(id),
  CONSTRAINT fk_assign_by      FOREIGN KEY (assigned_by)   REFERENCES users(id)
) ENGINE=InnoDB;

CREATE TABLE delivery_status_history (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  booking_id  BIGINT       NOT NULL,
  from_status VARCHAR(20)  NULL,
  to_status   VARCHAR(20)  NOT NULL,
  changed_by  BIGINT       NULL,
  note        VARCHAR(255) NULL,
  created_at  DATETIME(6)  NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  INDEX idx_dsh_booking (booking_id, created_at),
  CONSTRAINT fk_dsh_booking FOREIGN KEY (booking_id) REFERENCES bookings(id),
  CONSTRAINT fk_dsh_user    FOREIGN KEY (changed_by) REFERENCES users(id)
) ENGINE=InnoDB;
