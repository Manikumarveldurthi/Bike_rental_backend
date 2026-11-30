-- DEVELOPMENT ONLY (loaded by the dev profile). Names, prices and plates are placeholders, not real inventory.
INSERT INTO bike_categories (name, slug) VALUES ('Scooter','scooter'), ('Commuter','commuter'), ('Cruiser','cruiser');
INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, mileage_kmpl, description, price_per_day, security_deposit)
SELECT id, 'Dev Scooter 110', 'DevBrand', 110, 'AUTOMATIC', 50.0, 'Placeholder scooter', 500, 2000 FROM bike_categories WHERE slug='scooter';
INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, mileage_kmpl, description, price_per_day, security_deposit)
SELECT id, 'Dev Commuter 150', 'DevBrand', 150, 'MANUAL', 45.0, 'Placeholder commuter', 700, 3000 FROM bike_categories WHERE slug='commuter';
INSERT INTO bike_models (category_id, name, brand, engine_cc, transmission, mileage_kmpl, description, price_per_day, security_deposit)
SELECT id, 'Dev Cruiser 350', 'DevBrand', 350, 'MANUAL', 35.0, 'Placeholder cruiser', 1500, 5000 FROM bike_categories WHERE slug='cruiser';
INSERT INTO bikes (model_id, registration_no) SELECT id, 'DEV-SC-0001' FROM bike_models WHERE name='Dev Scooter 110';
INSERT INTO bikes (model_id, registration_no) SELECT id, 'DEV-SC-0002' FROM bike_models WHERE name='Dev Scooter 110';
INSERT INTO bikes (model_id, registration_no) SELECT id, 'DEV-CM-0001' FROM bike_models WHERE name='Dev Commuter 150';
INSERT INTO bikes (model_id, registration_no) SELECT id, 'DEV-CR-0001' FROM bike_models WHERE name='Dev Cruiser 350';
