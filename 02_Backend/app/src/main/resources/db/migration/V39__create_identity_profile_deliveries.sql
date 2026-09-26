-- 프로필 이벤트의 수신처별 전달 상태(MSA 3b단계).
--
-- user-created·profile-changed 를 받는 읽기 모델이 둘이 됐다 — app 의 user_profiles 와 artwork-service 의
-- creator_profiles. identity_outbox 행 하나의 status 로는 "한 곳에는 갔고 한 곳은 재시도 중"을 적을 수 없어
-- 수신처마다 한 줄씩 둔다. 모든 수신처가 끝나면(DELIVERED, 하나라도 FAILED 면 FAILED) outbox 행을 닫는다.
-- 가입 보상(wallet-linked)은 받는 곳이 하나라 지금처럼 outbox 행의 status 를 쓴다.
CREATE TABLE identity.identity_profile_deliveries (
    outbox_id         bigint       NOT NULL,
    consumer          varchar(40)  NOT NULL,
    status            varchar(20)  NOT NULL DEFAULT 'PENDING',
    delivery_attempts integer      NOT NULL DEFAULT 0,
    next_attempt_at   timestamptz,
    delivered_at      timestamptz,
    last_error        varchar(500),

    CONSTRAINT pk_identity_profile_deliveries PRIMARY KEY (outbox_id, consumer),
    CONSTRAINT fk_identity_profile_deliveries_outbox
        FOREIGN KEY (outbox_id) REFERENCES identity.identity_outbox (id) ON DELETE CASCADE,
    CONSTRAINT ck_identity_profile_deliveries_status CHECK (status IN ('PENDING', 'DELIVERED', 'FAILED')),
    CONSTRAINT ck_identity_profile_deliveries_attempts CHECK (delivery_attempts >= 0)
);
