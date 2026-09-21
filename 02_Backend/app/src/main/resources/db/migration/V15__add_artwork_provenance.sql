ALTER TABLE artworks
    ADD COLUMN origin varchar(20),
    ADD COLUMN image_keccak256_hash varchar(64),
    ADD COLUMN onchain_work_id numeric(78, 0),
    ADD COLUMN onchain_confirmed_at timestamptz;

UPDATE artworks artwork
SET origin = CASE
    WHEN EXISTS (
        SELECT 1
        FROM studio_generate_jobs studio_job
        WHERE studio_job.artwork_id = artwork.id
    ) THEN 'GENERATED'
    ELSE 'UPLOADED'
END;

ALTER TABLE artworks
    ALTER COLUMN origin SET NOT NULL,
    ADD CONSTRAINT ck_artworks_origin CHECK (origin IN ('GENERATED', 'UPLOADED')),
    ADD CONSTRAINT ck_artworks_image_keccak256_hash CHECK (
        image_keccak256_hash IS NULL OR image_keccak256_hash ~ '^[0-9a-f]{64}$'
    ),
    ADD CONSTRAINT ck_artworks_onchain_work_id_positive CHECK (
        onchain_work_id IS NULL OR onchain_work_id > 0
    ),
    ADD CONSTRAINT ck_artworks_onchain_confirmation_pair CHECK (
        (onchain_work_id IS NULL AND onchain_confirmed_at IS NULL)
        OR (onchain_work_id IS NOT NULL AND onchain_confirmed_at IS NOT NULL)
    );

CREATE UNIQUE INDEX uk_artworks_onchain_work_id
    ON artworks (onchain_work_id)
    WHERE onchain_work_id IS NOT NULL;

CREATE INDEX idx_artworks_origin ON artworks (origin);
