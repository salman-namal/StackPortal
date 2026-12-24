ALTER TABLE purchase_order
  ADD COLUMN IF NOT EXISTS completed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS cancelled_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS cancellation_reason VARCHAR(500);

ALTER TABLE purchase_arrival
  ADD COLUMN IF NOT EXISTS received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  ADD COLUMN IF NOT EXISTS receipt_reference VARCHAR(100);

CREATE TABLE IF NOT EXISTS stock_movement (
  id BIGSERIAL PRIMARY KEY,
  purchase_order_id BIGINT NOT NULL REFERENCES purchase_order,
  purchase_order_line_id BIGINT NOT NULL REFERENCES purchase_order_line,
  variant_id BIGINT NOT NULL REFERENCES product_variant,
  quantity INTEGER NOT NULL CHECK (quantity > 0),
  movement_type VARCHAR(32) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE(purchase_order_line_id, movement_type)
);

CREATE INDEX IF NOT EXISTS stock_movement_variant_idx ON stock_movement(variant_id);
