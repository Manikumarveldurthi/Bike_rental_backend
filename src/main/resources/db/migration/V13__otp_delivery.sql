-- V13: where verification codes are sent. WHATSAPP | EMAIL | BOTH.
-- BOTH is the default so testing works whichever channel happens to be set up; an e-mailed code proves access to the
-- e-mail address, not to the phone, so use WHATSAPP (or a future SMS channel) if "mobile verified" must mean the phone itself.
INSERT INTO business_settings (setting_key, setting_value, description) VALUES
  ('otp.delivery', 'BOTH', 'Where the 6-digit mobile verification code is sent: WHATSAPP, EMAIL or BOTH');
