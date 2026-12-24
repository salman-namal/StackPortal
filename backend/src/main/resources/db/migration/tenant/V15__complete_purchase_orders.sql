ALTER TABLE purchase_order
  ADD COLUMN IF NOT EXISTS po_number VARCHAR(40),
  ADD COLUMN IF NOT EXISTS expected_delivery_date DATE,
  ADD COLUMN IF NOT EXISTS notes VARCHAR(2000) NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS status VARCHAR(24) NOT NULL DEFAULT 'ORDERED',
  ADD COLUMN IF NOT EXISTS order_discount_type VARCHAR(12),
  ADD COLUMN IF NOT EXISTS order_discount_value NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS default_tax_name VARCHAR(40) NOT NULL DEFAULT 'No tax',
  ADD COLUMN IF NOT EXISTS default_tax_rate NUMERIC(7,4) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS subtotal NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS discount_total NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS tax_total NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS grand_total NUMERIC(14,2) NOT NULL DEFAULT 0;

UPDATE purchase_order SET po_number='PO-' || lpad(id::text, 6, '0') WHERE po_number IS NULL;
ALTER TABLE purchase_order ALTER COLUMN po_number SET NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS purchase_order_po_number_unique ON purchase_order(po_number);

ALTER TABLE purchase_order_line
  ADD COLUMN IF NOT EXISTS discount_type VARCHAR(12),
  ADD COLUMN IF NOT EXISTS discount_value NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS tax_name VARCHAR(40),
  ADD COLUMN IF NOT EXISTS tax_rate NUMERIC(7,4),
  ADD COLUMN IF NOT EXISTS line_subtotal NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS line_discount NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS line_tax NUMERIC(14,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS line_total NUMERIC(14,2) NOT NULL DEFAULT 0;

UPDATE purchase_order_line SET line_subtotal=round(quantity*unit_cost,2), line_total=round(quantity*unit_cost,2) WHERE line_total=0;
CREATE INDEX IF NOT EXISTS purchase_order_status_idx ON purchase_order(status);
CREATE INDEX IF NOT EXISTS product_variant_sku_idx ON product_variant(sku);
CREATE INDEX IF NOT EXISTS product_variant_barcode_idx ON product_variant(barcode);
