-- 제재 → Identity 계정 상태 전달 outbox(MSA 6단계, 결정 #6 → #30).
--
-- 관리자가 정지·해제를 정하면 user_sanctions 기록과 같은 트랜잭션에서 "이 사용자를 이 상태로" 라는 의도를 여기에
-- 남긴다. relay 가 커밋 뒤 Identity 내부 API(POST /internal/v1/users/{id}/status)로 전달한다 — 트랜잭션 안에서 HTTP 를
-- 기다리지 않고, app 이 identity.users 에 직접 쓰지도 않는다. 같은 사용자에 의도가 여럿 쌓이면 마지막 것만 보낸다
-- (상태를 정하는 요청이라 순서보다 최종 상태가 중요하다). Identity API 는 같은 상태 재요청을 그대로 성공시킨다.
CREATE TABLE account_status_outbox (
    id              bigserial     PRIMARY KEY,
    user_id         bigint        NOT NULL,
    target_status   varchar(20)   NOT NULL,
    reason          varchar(500),
    status          varchar(20)   NOT NULL DEFAULT 'PENDING',
    attempts        integer       NOT NULL DEFAULT 0,
    next_attempt_at timestamptz   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_error      varchar(500),
    created_at      timestamptz   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at    timestamptz,

    CONSTRAINT ck_account_status_outbox_target CHECK (target_status IN ('ACTIVE', 'SUSPENDED')),
    -- SUPERSEDED: 같은 사용자의 더 새 의도가 있어 보내지 않았다. FAILED: Identity 가 거절(없는 사용자·갈 수 없는 전이)
    CONSTRAINT ck_account_status_outbox_status CHECK (status IN ('PENDING', 'DELIVERED', 'SUPERSEDED', 'FAILED')),
    CONSTRAINT ck_account_status_outbox_attempts CHECK (attempts >= 0)
);

CREATE INDEX idx_account_status_outbox_due
    ON account_status_outbox (next_attempt_at)
    WHERE status = 'PENDING';
