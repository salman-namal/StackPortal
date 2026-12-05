CREATE TABLE supplier_store (
 id BIGSERIAL PRIMARY KEY,
 name VARCHAR(160) NOT NULL,
 city VARCHAR(100) NOT NULL DEFAULT '',
 phone VARCHAR(40) NOT NULL DEFAULT '',
 address VARCHAR(250) NOT NULL DEFAULT ''
);
CREATE UNIQUE INDEX supplier_store_name ON supplier_store(lower(name));
INSERT INTO supplier_store(name)
SELECT min(trim(supplier)) FROM purchase_order GROUP BY lower(trim(supplier));
ALTER TABLE purchase_order ADD COLUMN supplier_id BIGINT REFERENCES supplier_store;
UPDATE purchase_order p SET supplier_id=s.id FROM supplier_store s WHERE lower(trim(p.supplier))=lower(s.name);
ALTER TABLE purchase_order ALTER COLUMN supplier_id SET NOT NULL;
CREATE INDEX purchase_order_supplier_idx ON purchase_order(supplier_id);
-- Keep older clients that submit a supplier name compatible with the directory.
CREATE FUNCTION assign_purchase_supplier() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
 INSERT INTO supplier_store(name) VALUES(trim(NEW.supplier))
 ON CONFLICT(lower(name)) DO UPDATE SET name=supplier_store.name
 RETURNING id,name INTO NEW.supplier_id,NEW.supplier;
 RETURN NEW;
END $$;
CREATE TRIGGER purchase_supplier BEFORE INSERT ON purchase_order
 FOR EACH ROW EXECUTE FUNCTION assign_purchase_supplier();
CREATE UNIQUE INDEX category_name_folded ON category(lower(name));
