-- 001_schema.sql — 최초 스키마.
--
-- 이 디렉터리의 스크립트는 볼륨이 "비어 있을 때 단 한 번만" 실행된다.
-- 이미 데이터가 있는 서버에서는 이 파일을 고쳐도 아무 일도 일어나지 않는다.
-- 스키마를 바꾸려면 002_xxx.sql 을 새로 만든다. 이 파일은 손대지 않는다.
--
-- 도메인 테이블(user, round, submission, vote ...)은 여기 두지 않는다.
-- Spring Boot 쪽 마이그레이션이 관리한다. 여기에는
-- "애플리케이션보다 먼저 있어야 하는 것"만 둔다.
--
-- 모든 문장은 멱등해야 한다. 두 번 실행해도 안전해야 한다.

BEGIN;

-- ────────────────────────────────────────────────────────── 확장
-- gen_random_uuid() 를 쓰기 위함. PG13+ 는 pgcrypto 없이도 되지만 명시해 둔다.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- ────────────────────────────────────────────────────────── 체인 이벤트 멱등성
-- CLAUDE.md 아키텍처 불변 규칙 3:
--   체인 이벤트 처리는 멱등해야 한다. tx_hash + log_index 가 유니크 키다.
--   재시도는 반드시 발생한다.
--
-- 이 테이블은 리스너가 같은 이벤트를 두 번 넘겼을 때 두 번째를 튕겨내는
-- 유일한 방어선이다. 애플리케이션 코드보다 먼저 존재해야 하므로 여기 둔다.
-- 쓰기 주체는 Spring Boot 하나뿐이다 (규칙 1). 리스너는 내부 REST로 넘긴다.
CREATE TABLE IF NOT EXISTS chain_event (
    id            BIGSERIAL    PRIMARY KEY,
    tx_hash       CHAR(66)     NOT NULL,   -- 0x + 64 hex
    log_index     INTEGER      NOT NULL,
    block_number  BIGINT       NOT NULL,
    contract_addr CHAR(42)     NOT NULL,   -- 0x + 40 hex
    event_name    VARCHAR(64)  NOT NULL,
    payload       JSONB        NOT NULL,
    processed_at  TIMESTAMPTZ,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- 멱등성의 핵심. 이 제약이 없으면 리스너 재시도가 중복 정산을 만든다.
CREATE UNIQUE INDEX IF NOT EXISTS uq_chain_event_tx_log
    ON chain_event (tx_hash, log_index);

-- 재처리 대상(아직 처리되지 않은 이벤트) 조회용 부분 인덱스.
CREATE INDEX IF NOT EXISTS ix_chain_event_unprocessed
    ON chain_event (block_number)
    WHERE processed_at IS NULL;

-- 리오그 처리 시 특정 블록 이후를 되감기 위함.
CREATE INDEX IF NOT EXISTS ix_chain_event_block
    ON chain_event (block_number DESC);

-- ────────────────────────────────────────────────────────── 리스너 재시작 지점
-- 리스너가 죽었다 살아났을 때 어느 블록부터 다시 읽을지 기록한다.
-- 컨트랙트마다 배포 블록이 다르므로 주소별로 둔다.
CREATE TABLE IF NOT EXISTS chain_cursor (
    contract_addr    CHAR(42)    PRIMARY KEY,
    last_block       BIGINT      NOT NULL DEFAULT 0,
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMIT;
