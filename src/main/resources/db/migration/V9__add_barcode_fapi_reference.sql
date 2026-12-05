-- GTIN barcode is separate from the manufacturer catalogue article.
ALTER TABLE part ADD COLUMN barcode VARCHAR(14);
ALTER TABLE part ADD COLUMN fapi_manufacturer_id BIGINT;
CREATE INDEX idx_part_barcode ON part(barcode);
CREATE INDEX idx_part_fapi_manufacturer_article ON part(fapi_manufacturer_id, article);
