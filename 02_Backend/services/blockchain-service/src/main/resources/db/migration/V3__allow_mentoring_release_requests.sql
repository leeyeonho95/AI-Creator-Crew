ALTER TABLE blockchain_requests
    DROP CONSTRAINT ck_blockchain_requests_request_type;

ALTER TABLE blockchain_requests
    ADD CONSTRAINT ck_blockchain_requests_request_type CHECK (request_type IN (
        'ACCRUED_REWARD', 'SESSION_REWARD', 'GAME_REWARD', 'WORK_REGISTRATION',
        'MENTORING_RELEASE', 'SEASON_SEAL', 'VOTE_BATCH_ANCHOR', 'RANKING_SNAPSHOT_ANCHOR'
    ));

ALTER TABLE blockchain_requests
    DROP CONSTRAINT ck_blockchain_requests_reference_type;

ALTER TABLE blockchain_requests
    ADD CONSTRAINT ck_blockchain_requests_reference_type CHECK (reference_type IN (
        'WALLET', 'REWARD_CLAIM', 'ARTWORK', 'MENTORING_ESCROW', 'SEASON',
        'VOTE_BATCH', 'RANKING_SNAPSHOT'
    ));
