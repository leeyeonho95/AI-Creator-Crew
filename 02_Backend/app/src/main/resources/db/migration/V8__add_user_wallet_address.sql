ALTER TABLE users
    ADD COLUMN wallet_address varchar(42);

ALTER TABLE users
    ADD CONSTRAINT ck_users_wallet_address_format
    CHECK (
        wallet_address IS NULL
        OR wallet_address ~ '^0x[0-9a-f]{40}$'
    );

CREATE UNIQUE INDEX uk_users_wallet_address
    ON users (wallet_address)
    WHERE wallet_address IS NOT NULL;
