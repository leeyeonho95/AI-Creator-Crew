-- Ethereum transaction hashes are case-insensitive. Keep the one-receipt-one-job
-- invariant even when an existing client supplied uppercase hex.
DROP INDEX uk_studio_jobs_settle_tx_hash;

CREATE UNIQUE INDEX uk_studio_jobs_settle_tx_hash
    ON studio_generate_jobs (lower(settle_tx_hash))
    WHERE settle_tx_hash IS NOT NULL;
