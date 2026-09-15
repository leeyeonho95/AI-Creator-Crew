ALTER TABLE users
    ADD COLUMN is_mentor boolean NOT NULL DEFAULT false;

CREATE INDEX idx_users_mentor
    ON users (id)
    WHERE is_mentor = true;
