-- 생성 결과를 받은 뒤 작품 등록 전의 중간 상태(MSA 5단계, 상위 설계 §4.5·§11 "생성 성공 후 Artwork 등록 실패").
--
-- 지금까지는 결과 메시지 하나를 처리하는 동안 Artwork 등록과 잡 성공을 이어서 했다. Artwork 가 다른 서비스가 되면
-- 등록 호출이 실패할 수 있고, 그 사이에 메시지는 이미 소비됐다. 잡을 RESULT_RECEIVED 로 먼저 남기고, 같은 키(잡의
-- 출력 객체 키)로 등록을 다시 부른 뒤 SUCCEEDED 로 옮긴다.
--
-- RESULT_RECEIVED 는 끝난 상태가 아니고 토큰을 잡고 있다(그림은 이미 만들어졌다). 리퍼는 이 상태를 내리지 않는다 —
-- 데드라인은 GPU 가 답하기까지의 한도이고, 결과가 온 뒤에는 의미가 없다. 재시도가 한도를 넘으면 FAILED 로 닫아
-- 홀드를 푼다.
ALTER TABLE studio.studio_generate_jobs
    ADD COLUMN result_attempts        integer      NOT NULL DEFAULT 0,
    ADD COLUMN result_next_attempt_at timestamptz,
    ADD COLUMN result_last_error      varchar(500);

ALTER TABLE studio.studio_generate_jobs DROP CONSTRAINT ck_studio_jobs_status;
ALTER TABLE studio.studio_generate_jobs ADD CONSTRAINT ck_studio_jobs_status CHECK (status IN (
    'QUEUED', 'RUNNING', 'RESULT_RECEIVED', 'SUCCEEDED', 'FAILED', 'EXPIRED'
));

ALTER TABLE studio.studio_generate_jobs DROP CONSTRAINT ck_studio_jobs_completed_at;
ALTER TABLE studio.studio_generate_jobs ADD CONSTRAINT ck_studio_jobs_completed_at CHECK (
    (status IN ('QUEUED', 'RUNNING', 'RESULT_RECEIVED') AND completed_at IS NULL)
    OR (status IN ('SUCCEEDED', 'FAILED', 'EXPIRED') AND completed_at IS NOT NULL)
);

-- 받은 결과는 다음 등록 시각이 있어야 한다. 없으면 재시도 worker 가 영원히 집지 못한다.
ALTER TABLE studio.studio_generate_jobs ADD CONSTRAINT ck_studio_jobs_result_retry CHECK (
    status <> 'RESULT_RECEIVED' OR result_next_attempt_at IS NOT NULL
);
ALTER TABLE studio.studio_generate_jobs ADD CONSTRAINT ck_studio_jobs_result_attempts CHECK (result_attempts >= 0);

-- 재시도 worker 가 훑는 길
CREATE INDEX idx_studio_jobs_result_retry
    ON studio.studio_generate_jobs (result_next_attempt_at)
    WHERE status = 'RESULT_RECEIVED';
