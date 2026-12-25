ALTER TABLE users ADD COLUMN IF NOT EXISTS first_name VARCHAR(75);
ALTER TABLE users ADD COLUMN IF NOT EXISTS last_name VARCHAR(75);
ALTER TABLE users ADD COLUMN IF NOT EXISTS phone VARCHAR(30);
ALTER TABLE users ADD COLUMN IF NOT EXISTS address VARCHAR(500);
ALTER TABLE users ADD COLUMN IF NOT EXISTS profile_picture BYTEA;
ALTER TABLE users ADD COLUMN IF NOT EXISTS profile_picture_type VARCHAR(20);
ALTER TABLE users ADD COLUMN IF NOT EXISTS credential_version BIGINT NOT NULL DEFAULT 0;

-- Fail safely if legacy case/whitespace duplicates exist; review before migration.
CREATE UNIQUE INDEX IF NOT EXISTS uk_users_email_normalized ON users (lower(btrim(email)));
CREATE UNIQUE INDEX IF NOT EXISTS uk_users_username_normalized ON users (lower(btrim(username)));
