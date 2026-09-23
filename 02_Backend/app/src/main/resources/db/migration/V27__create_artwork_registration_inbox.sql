-- Transitional Artwork receiver. This table moves with Artwork when its DB is split.
CREATE TABLE artwork_registration_inbox (
    event_id varchar(160) PRIMARY KEY,
    request_id varchar(120) NOT NULL UNIQUE,
    schema_version smallint NOT NULL,
    artwork_id bigint NOT NULL REFERENCES artworks (id) ON DELETE RESTRICT,
    work_id numeric(78, 0) NOT NULL,
    confirmed_at timestamptz NOT NULL,
    received_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_artwork_registration_inbox_artwork CHECK (artwork_id > 0),
    CONSTRAINT ck_artwork_registration_inbox_version CHECK (schema_version = 1),
    CONSTRAINT ck_artwork_registration_inbox_work CHECK (work_id > 0)
);
