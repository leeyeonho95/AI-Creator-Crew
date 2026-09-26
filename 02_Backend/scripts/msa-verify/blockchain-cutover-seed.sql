-- 이관 검증용 합성 데이터 (로컬 전용). 상태·종류·자기 참조를 골고루 넣는다.
BEGIN;
ALTER TABLE blockchain_requests DROP CONSTRAINT ck_blockchain_requests_final_attempt;

INSERT INTO blockchain_requests (id, request_id, request_type, reference_type, reference_id, canonical_payload,
        payload_hash, status, next_retry_at, completed_at, version) VALUES
 (101, 'reward:accrued:0x1111111111111111111111111111111111111111', 'ACCRUED_REWARD', 'WALLET',
  '0x1111111111111111111111111111111111111111', 'ACCRUED|v1|0x1111', repeat('a', 64), 'CONFIRMED', NULL, now() - interval '3 days', 2),
 (102, 'reward:session:9001', 'SESSION_REWARD', 'REWARD_CLAIM', '9001', 'SESSION_REWARD|v1|9001|0x1111|10',
  repeat('b', 64), 'SUBMITTED', NULL, NULL, 1),
 (103, 'reward:game:9002', 'GAME_REWARD', 'REWARD_CLAIM', '9002', 'GAME_REWARD|v1|9002|0x1111|9',
  repeat('c', 64), 'REQUESTED', now() + interval '1 minute', NULL, 0),
 (104, 'work:77', 'WORK_REGISTRATION', 'ARTWORK', '77', 'WORK|v1|77', repeat('d', 64), 'CONFIRMED', NULL,
  now() - interval '1 day', 3),
 (105, 'reward:session:9003', 'SESSION_REWARD', 'REWARD_CLAIM', '9003', 'SESSION_REWARD|v1|9003|0x2222|3',
  repeat('e', 64), 'REJECTED', NULL, now() - interval '2 hours', 1),
 (106, 'reward:session:9004', 'SESSION_REWARD', 'REWARD_CLAIM', '9004', 'SESSION_REWARD|v1|9004|0x2222|3',
  repeat('f', 64), 'UNKNOWN', NULL, NULL, 1);

-- 104 는 첫 시도가 교체(REPLACED)되고 두 번째 시도로 확정됐다. 교체된 시도가 뒤 시도를 가리킨다
INSERT INTO blockchain_transaction_attempts (id, blockchain_request_id, attempt_no, status, chain_id,
        contract_address, tx_hash, nonce, replaced_attempt_id, block_number, block_hash, confirmation_count,
        error_code, error_message, submitted_at, confirmed_at, version) VALUES
 (201, 101, 1, 'CONFIRMED', 31221, '0x23bf5f21cCA3777722b297e1Af38dE9692a9A03e', '0x' || repeat('1', 64), 5, NULL,
  1000, '0x' || repeat('9', 64), 12, NULL, NULL, now() - interval '3 days', now() - interval '3 days', 1),
 (202, 102, 1, 'SUBMITTED', 31221, NULL, '0x' || repeat('2', 64), 6, NULL, NULL, NULL, 0, NULL, NULL, now(), NULL, 0),
 (203, 104, 1, 'REPLACED', 31221, NULL, '0x' || repeat('3', 64), 7, 204, NULL, NULL, 0, NULL, NULL, now(), NULL, 1),
 (204, 104, 2, 'CONFIRMED', 31221, NULL, '0x' || repeat('4', 64), 7, NULL, 1001, '0x' || repeat('8', 64), 12,
  NULL, NULL, now(), now() - interval '1 day', 1),
 (205, 105, 1, 'REJECTED', 31221, NULL, NULL, NULL, NULL, NULL, NULL, 0, 'DAILY_CAP_EXCEEDED', '한도 초과', NULL, NULL, 0),
 (206, 106, 1, 'UNKNOWN', 31221, NULL, '0x' || repeat('6', 64), 8, NULL, NULL, NULL, 0, 'TIMEOUT', NULL, now(), NULL, 0);

UPDATE blockchain_requests SET final_attempt_id = 201 WHERE id = 101;
UPDATE blockchain_requests SET final_attempt_id = 204 WHERE id = 104;
ALTER TABLE blockchain_requests ADD CONSTRAINT ck_blockchain_requests_final_attempt CHECK (
    (status = 'CONFIRMED' AND final_attempt_id IS NOT NULL)
    OR (status <> 'CONFIRMED' AND final_attempt_id IS NULL));
COMMIT;
SELECT request_type, status, count(*) FROM blockchain_requests GROUP BY 1, 2 ORDER BY 1, 2;
