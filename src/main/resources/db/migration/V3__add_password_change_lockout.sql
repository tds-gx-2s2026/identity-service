ALTER TABLE users
    ADD COLUMN failed_password_change_attempts INTEGER NOT NULL DEFAULT 0;

ALTER TABLE users ADD CONSTRAINT ck_users_failed_password_change_attempts
    CHECK (failed_password_change_attempts >= 0);
