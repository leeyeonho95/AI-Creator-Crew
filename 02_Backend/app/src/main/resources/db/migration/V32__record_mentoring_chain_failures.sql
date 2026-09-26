-- 멘토링 지급·기한 반환이 체인에서 되돌릴 수 없게 끝났다(REJECTED·VOIDED)는 기록(MSA 1단계, 이슈 11).
--
-- 전에는 reconciler 가 이런 스레드를 매 분 다시 조회하며 warn 로그만 남겼다. 다시 보내도 같은 답이므로
-- 여기에 적고 재검사에서 뺀다. 운영자는 아래로 찾아 원인을 본다.
--   SELECT id, status, chain_failure_status, chain_failed_at FROM mentoring_threads
--    WHERE chain_failed_at IS NOT NULL;
-- 원인을 고친 뒤 두 열을 NULL 로 되돌리면 reconciler 가 같은 요청을 다시 확인한다.
ALTER TABLE mentoring_threads ADD COLUMN chain_failure_status varchar(16);
ALTER TABLE mentoring_threads ADD COLUMN chain_failed_at timestamptz;
ALTER TABLE mentoring_threads ADD CONSTRAINT ck_mentoring_chain_failure CHECK (
    (chain_failure_status IS NULL AND chain_failed_at IS NULL)
    OR (chain_failure_status IN ('REJECTED', 'VOIDED') AND chain_failed_at IS NOT NULL)
);
