CREATE TABLE category (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL UNIQUE,
    tracking_mode VARCHAR(20) NOT NULL
);
INSERT INTO category(name, tracking_mode) VALUES
    ('AC', 'SERIAL'), ('Geyser', 'SERIAL'), ('Phone', 'IMEI'), ('Bike', 'ENGINE_CHASSIS');

CREATE TABLE product (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    brand VARCHAR(100) NOT NULL,
    model VARCHAR(100) NOT NULL,
    primary_category_id BIGINT NOT NULL REFERENCES category,
    photo TEXT,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE TABLE product_extra_category (
    product_id BIGINT NOT NULL REFERENCES product,
    category_id BIGINT NOT NULL REFERENCES category,
    PRIMARY KEY(product_id, category_id)
);
CREATE INDEX product_primary_category_idx ON product(primary_category_id);
CREATE INDEX product_extra_category_idx ON product_extra_category(category_id);
CREATE TABLE product_variant (
    id BIGSERIAL PRIMARY KEY,
    product_id BIGINT NOT NULL REFERENCES product,
    attributes JSONB NOT NULL DEFAULT '{}',
    sku VARCHAR(50) NOT NULL UNIQUE,
    barcode VARCHAR(50) NOT NULL UNIQUE,
    cash_price NUMERIC(14,2) NOT NULL CHECK (cash_price >= 0),
    active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX product_variant_active_options ON product_variant(product_id, attributes) WHERE active;
