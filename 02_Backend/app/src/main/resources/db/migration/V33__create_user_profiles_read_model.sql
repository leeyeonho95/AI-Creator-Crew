-- 사용자 공개 프로필 읽기 모델(MSA 2b단계, features/identity/msa-identity-service.md §6.2).
--
-- Identity 밖 코드(작품·평가·멘토링·리포트·관리자)는 users 를 JOIN 하지 않고 이 표를 읽는다. Identity 가
-- identity.user-created·identity.profile-changed 를 보내면 app 의 수신부가 갱신한다. 서비스 간 FK 는 두지 않는다.
-- 지금은 받는 쪽이 모두 app 이라 한 벌이다. 서비스가 나뉘면 각자 자기 복사본을 갖는다.
CREATE TABLE user_profiles (
    user_id        bigint       PRIMARY KEY,
    nickname       varchar(50)  NOT NULL,
    handle         varchar(20),
    profile_image  varchar(1024),
    status         varchar(20)  NOT NULL,
    is_mentor      boolean      NOT NULL DEFAULT false,
    wallet_address varchar(42),
    -- Identity 의 users.version. 이보다 낮은 이벤트는 버린다
    version        bigint       NOT NULL,
    created_at     timestamptz,
    updated_at     timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_user_profiles_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'WITHDRAWN'))
);

-- handle 은 Identity 가 유일성을 지킨다. 여기서 다시 막으면 이벤트 순서에 따라 수신이 실패할 수 있어 일반 색인만 둔다
CREATE INDEX ix_user_profiles_handle_lower ON user_profiles (lower(handle));

-- 받은 이벤트. eventId 로 같은 이벤트의 재전달을 거른다
CREATE TABLE identity_event_inbox (
    event_id    varchar(160) PRIMARY KEY,
    event_type  varchar(80)  NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 지금 있는 사용자로 채운다. 이 migration 전에 쌓인 이벤트는 버전이 같거나 낮아 도착해도 버려진다.
-- 같은 DB 를 쓰는 전환기라서 가능한 한 번짜리 복사다. DB 가 나뉜 뒤에는 이벤트로만 채운다.
INSERT INTO user_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address, version,
                           created_at)
SELECT id, nickname, handle, profile_image, status, is_mentor, wallet_address, version, created_at
FROM users;
