BEGIN;

ALTER TABLE app_users
  ADD COLUMN IF NOT EXISTS about TEXT NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT now();

ALTER TABLE app_users
  ADD CONSTRAINT app_users_display_name_length
    CHECK (char_length(display_name) <= 60),
  ADD CONSTRAINT app_users_about_length
    CHECK (char_length(about) <= 280);

COMMIT;
