ALTER TABLE users
    ADD CONSTRAINT ck_users_nickname_length
        CHECK (char_length(btrim(nickname)) BETWEEN 2 AND 12);

CREATE UNIQUE INDEX uk_users_nickname_normalized
    ON users (lower(btrim(nickname)));
