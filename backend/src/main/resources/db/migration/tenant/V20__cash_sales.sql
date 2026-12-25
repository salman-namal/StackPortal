CREATE TABLE sales_order (
 id BIGSERIAL PRIMARY KEY, request_key UUID NOT NULL UNIQUE, request_body JSONB NOT NULL,
 customer_id BIGINT REFERENCES customer(id), customer_name VARCHAR(160) NOT NULL DEFAULT '', customer_phone VARCHAR(20) NOT NULL DEFAULT '',
 subtotal NUMERIC(14,2) NOT NULL CHECK (subtotal >= 0), discount_total NUMERIC(14,2) NOT NULL CHECK (discount_total >= 0),
 grand_total NUMERIC(14,2) NOT NULL CHECK (grand_total >= 0), amount_received NUMERIC(14,2) NOT NULL CHECK (amount_received >= grand_total),
 change_returned NUMERIC(14,2) NOT NULL CHECK (change_returned >= 0), notes VARCHAR(1000) NOT NULL DEFAULT '',
 created_by VARCHAR(255) NOT NULL, created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX sales_order_customer_idx ON sales_order(customer_id, id DESC);
CREATE TABLE sales_order_line (
 id BIGSERIAL PRIMARY KEY, order_id BIGINT NOT NULL REFERENCES sales_order(id), variant_id BIGINT NOT NULL REFERENCES product_variant(id),
 product_name VARCHAR(300) NOT NULL, sku VARCHAR(50) NOT NULL, barcode VARCHAR(50) NOT NULL, tracking_mode VARCHAR(20) NOT NULL,
 quantity INTEGER NOT NULL CHECK(quantity > 0), unit_price NUMERIC(14,2) NOT NULL CHECK(unit_price >= 0), line_total NUMERIC(14,2) NOT NULL CHECK(line_total >= 0), UNIQUE(order_id,variant_id)
);
CREATE TABLE sales_order_line_unit (line_id BIGINT NOT NULL REFERENCES sales_order_line(id), stock_unit_id BIGINT NOT NULL REFERENCES stock_unit(id), PRIMARY KEY(line_id,stock_unit_id));
CREATE INDEX sales_order_line_unit_stock_idx ON sales_order_line_unit(stock_unit_id);
