ALTER TABLE users ADD COLUMN admin_failed_login_attempts INTEGER NOT NULL DEFAULT 0;

ALTER TABLE users ADD CONSTRAINT ck_users_admin_failed_login_attempts
    CHECK (admin_failed_login_attempts >= 0);

ALTER TABLE users ADD COLUMN admin_locked_until TIMESTAMP WITH TIME ZONE;
