CREATE TABLE inventory_adjustment (
    id BIGSERIAL PRIMARY KEY,
    request_key UUID NOT NULL UNIQUE,
    adjustment_type VARCHAR(20) NOT NULL CHECK (adjustment_type IN ('DAMAGED','LOST','SUPPLIER_RETURN')),
    variant_id BIGINT NOT NULL REFERENCES product_variant(id),
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    reason VARCHAR(1000) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE inventory_adjustment_unit (
    adjustment_id BIGINT NOT NULL REFERENCES inventory_adjustment(id),
    stock_unit_id BIGINT NOT NULL REFERENCES stock_unit(id),
    PRIMARY KEY (adjustment_id, stock_unit_id)
);
CREATE TABLE inventory_adjustment_reversal (
    id BIGSERIAL PRIMARY KEY,
    adjustment_id BIGINT NOT NULL UNIQUE REFERENCES inventory_adjustment(id),
    reason VARCHAR(1000) NOT NULL,
    created_by VARCHAR(255) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX inventory_adjustment_created_idx ON inventory_adjustment(created_at DESC, id DESC);
