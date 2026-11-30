-- V7: indexes found necessary by load-testing 1M customers / 300k bookings (see docs/PERFORMANCE.md).
-- Admin search is "starts with" so it can use these indexes (a leading-wildcard LIKE can never use an index).
-- On a large production table these are online DDL operations in InnoDB; run in a quiet period anyway.
ALTER TABLE users    ADD INDEX idx_users_full_name (full_name);
ALTER TABLE bookings ADD INDEX idx_bookings_customer_name (customer_name),
                     ADD INDEX idx_bookings_customer_phone (customer_phone),
                     ADD INDEX idx_bookings_created (created_at),
                     ADD INDEX idx_bookings_status_model (status, model_id);   -- covers "most booked bikes" without touching table rows
-- Covers total and monthly revenue as index-only scans.
ALTER TABLE payments ADD INDEX idx_payments_status_captured (status, captured_at, amount);
