CREATE TABLE stock_import (
 id BIGSERIAL PRIMARY KEY, request_key UUID NOT NULL UNIQUE, body JSONB NOT NULL,
 supplier TEXT NOT NULL, invoice TEXT NOT NULL, purchase_date DATE NOT NULL,
 order_id BIGINT REFERENCES purchase_order
);
CREATE UNIQUE INDEX stock_import_invoice ON stock_import(lower(supplier),lower(invoice));
ALTER TABLE purchase_arrival ADD COLUMN import_id BIGINT REFERENCES stock_import;
