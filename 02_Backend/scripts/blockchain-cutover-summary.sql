-- Blockchain 표 이관 대조(6단계 운영 전환). 원본(공용 DB 의 public)과 대상(Blockchain 전용 DB)에서 **똑같이** 실행해
-- 두 결과를 글자 단위로 비교한다. 한 줄이라도 다르면 이관이 틀렸거나, export 뒤에 원본에 쓰기가 들어온 것이다.
--
--   psql -At -v ON_ERROR_STOP=1 -f blockchain-cutover-summary.sql   (06_Infra/scripts/msa-cutover.sh 가 부른다)
--
-- 건수·최대 id·상태별 건수·진행 중(제출·확정 대기) 건수와, export 한 열 전부의 해시를 낸다. 시간대에 따라 timestamptz 글자가
-- 달라지지 않게 UTC 로 고정한다. 두 DB 의 열 타입(char/varchar)이 달라도 글자는 같다.
SET TimeZone = 'UTC';

SELECT 'requests.count|' || count(*) FROM blockchain_requests;
SELECT 'requests.max_id|' || coalesce(max(id), 0) FROM blockchain_requests;
SELECT 'requests.status.' || status || '|' || count(*) FROM blockchain_requests GROUP BY status ORDER BY status;
SELECT 'requests.type.' || request_type || '|' || count(*) FROM blockchain_requests GROUP BY request_type ORDER BY request_type;
SELECT 'requests.in_flight|' || count(*) FROM blockchain_requests
 WHERE status IN ('SUBMITTING', 'SUBMITTED', 'CONFIRMING', 'UNKNOWN');
SELECT 'requests.rows_md5|' || md5(coalesce(string_agg(concat_ws('|',
        id, request_id, request_type, reference_type, reference_id, md5(canonical_payload), payload_hash, status,
        final_attempt_id, next_retry_at, created_at, updated_at, completed_at, version), E'\n' ORDER BY id), ''))
  FROM blockchain_requests;

SELECT 'attempts.count|' || count(*) FROM blockchain_transaction_attempts;
SELECT 'attempts.max_id|' || coalesce(max(id), 0) FROM blockchain_transaction_attempts;
SELECT 'attempts.status.' || status || '|' || count(*) FROM blockchain_transaction_attempts GROUP BY status ORDER BY status;
SELECT 'attempts.with_tx_hash|' || count(*) FROM blockchain_transaction_attempts WHERE tx_hash IS NOT NULL;
SELECT 'attempts.rows_md5|' || md5(coalesce(string_agg(concat_ws('|',
        id, blockchain_request_id, attempt_no, status, chain_id, contract_address, tx_hash, nonce, replaced_attempt_id,
        block_number, block_hash, confirmation_count, error_code, error_message, created_at, submitted_at, confirmed_at,
        updated_at, version), E'\n' ORDER BY id), ''))
  FROM blockchain_transaction_attempts;
