CREATE TABLE purchase_order (
    id BIGSERIAL PRIMARY KEY,
    supplier VARCHAR(160) NOT NULL,
    ordered_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    request_key UUID NOT NULL UNIQUE,
    request_body JSONB NOT NULL
);
CREATE TABLE purchase_order_line (
    id BIGSERIAL PRIMARY KEY,
    order_id BIGINT NOT NULL REFERENCES purchase_order,
    variant_id BIGINT NOT NULL REFERENCES product_variant,
    description TEXT NOT NULL,
    tracking_mode VARCHAR(20) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    received INTEGER NOT NULL DEFAULT 0 CHECK (received BETWEEN 0 AND quantity),
    unit_cost NUMERIC(14,2) NOT NULL CHECK (unit_cost >= 0),
    UNIQUE(order_id, variant_id)
);
CREATE TABLE purchase_arrival (
    id BIGSERIAL PRIMARY KEY,
    line_id BIGINT NOT NULL REFERENCES purchase_order_line,
    request_key UUID NOT NULL UNIQUE,
    request_body JSONB NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    posted_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE stock_unit (
    id BIGSERIAL PRIMARY KEY,
    arrival_id BIGINT NOT NULL REFERENCES purchase_arrival,
    variant_id BIGINT NOT NULL REFERENCES product_variant,
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE'
);
CREATE INDEX stock_unit_variant_status ON stock_unit(variant_id,status);
CREATE TABLE stock_identifier (
    unit_id BIGINT NOT NULL REFERENCES stock_unit,
    kind VARCHAR(12) NOT NULL,
    value VARCHAR(100) NOT NULL,
    PRIMARY KEY(kind,value)
);
