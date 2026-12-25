CREATE TABLE customer (
  id BIGSERIAL PRIMARY KEY,
  type VARCHAR(20) NOT NULL CHECK (type IN ('INDIVIDUAL','COMPANY')),
  name VARCHAR(160) NOT NULL CHECK (length(trim(name)) > 0),
  contact_person VARCHAR(160) NOT NULL DEFAULT '',
  mobile VARCHAR(20) NOT NULL CHECK (mobile ~ '^\+?[0-9]{7,15}$'),
  address VARCHAR(500) NOT NULL DEFAULT '',
  notes VARCHAR(1000) NOT NULL DEFAULT '',
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by VARCHAR(255) NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX customer_mobile_unique ON customer (mobile);
CREATE INDEX customer_active_name_idx ON customer (active, lower(name), id);
