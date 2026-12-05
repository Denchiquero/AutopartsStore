-- Small, deliberately limited demo data sourced from the user's FAPI output for
-- VOLVO XC90 I (275) D5 AWD, D 5244 T5, 120 kW, FAPI dt_type_id 109449.
-- Actual OE / aftermarket interchangeability and VIN-specific fitment are NOT
-- asserted. Prices and stock are fictional for a school project demo.

ALTER TABLE vehicle_application ADD COLUMN fapi_modification_id BIGINT;
CREATE UNIQUE INDEX uq_vehicle_application_fapi_modification
    ON vehicle_application(fapi_modification_id)
    WHERE fapi_modification_id IS NOT NULL;

INSERT INTO manufacturer(name, country)
VALUES ('VOLVO', 'Sweden'), ('ASYSUM', NULL)
ON CONFLICT (name) DO NOTHING;

INSERT INTO part_category(name, description)
VALUES ('Топливные форсунки', 'Топливные форсунки (демонстрационный каталог)')
ON CONFLICT (name) DO NOTHING;

-- Limit year range to the demonstrated 2008 selection. This is NOT a claim about
-- the exact production interval of the D5244T5 or an individual VIN.
INSERT INTO vehicle_application
    (make, model, generation, year_from, year_to, engine_code, power, fuel_type,
     fapi_modification_id)
VALUES ('VOLVO', 'XC90', 'I (275)', 2008, 2008, 'D5244T5', 120, 'diesel', 109449);

INSERT INTO part (name, sku, article, description, price, manufacturer_id, category_id)
SELECT sample.name, sample.sku, sample.article,
       'Артикул из ответа FAPI для модификации Volvo XC90 I D5244T5 (109449). '
       || 'Учебная цена и остаток. Необходима дополнительная сверка по VIN.',
       sample.price, manufacturer.id, category.id
FROM (VALUES
    ('Форсунка топливная BOSCH 0 445 110 251', 'FAPI-DEMO-BOSCH-0445110251', '0 445 110 251', 12900.00::numeric, 'Bosch'),
    ('Форсунка топливная BOSCH 0 986 435 125', 'FAPI-DEMO-BOSCH-0986435125', '0 986 435 125', 11900.00::numeric, 'Bosch'),
    ('Форсунка топливная ASYSUM 0800200587',    'FAPI-DEMO-ASYSUM-0800200587', '0800200587', 9200.00::numeric, 'ASYSUM'),
    ('Форсунка топливная ASYSUM 0800201419',    'FAPI-DEMO-ASYSUM-0800201419', '0800201419', 9400.00::numeric, 'ASYSUM'),
    ('Форсунка топливная VOLVO 30750283',      'FAPI-DEMO-VOLVO-30750283', '30750283', 18200.00::numeric, 'VOLVO'),
    ('Форсунка топливная VOLVO 30637375',      'FAPI-DEMO-VOLVO-30637375', '30637375', 17900.00::numeric, 'VOLVO'),
    ('Форсунка топливная VOLVO 30731567',      'FAPI-DEMO-VOLVO-30731567', '30731567', 18500.00::numeric, 'VOLVO')
) AS sample(name, sku, article, price, maker)
JOIN manufacturer ON manufacturer.name = sample.maker
CROSS JOIN part_category AS category
WHERE category.name = 'Топливные форсунки'
ON CONFLICT (sku) DO NOTHING;

INSERT INTO stock (part_id, quantity)
SELECT p.id, 3 FROM part p WHERE p.sku LIKE 'FAPI-DEMO-%'
ON CONFLICT (part_id) DO NOTHING;

INSERT INTO part_fitment (part_id, vehicle_application_id)
SELECT p.id, v.id FROM part p CROSS JOIN vehicle_application v
WHERE p.sku LIKE 'FAPI-DEMO-%' AND v.fapi_modification_id = 109449
ON CONFLICT (part_id, vehicle_application_id) DO NOTHING;
