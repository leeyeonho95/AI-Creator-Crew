-- Mentoring 전용 schema(6단계 정책 2, docs/features/msa-stage6-final-work-order.md B7).
--
-- 멘토링 대화·멘토 설정·답변 이미지를 mentoring schema 로 옮기고, 멘토 목록·대화 화면이 쓰던 사용자 표시 정보를
-- 이 schema 안의 회원 읽기 모델로 바꾼다. mentoring-service 는 이 schema 만 본다(currentSchema=mentoring). 성적·대표작은
-- Evaluation 내부 API, 작품 썸네일·크기는 Artwork 내부 API, 계정 상태·지갑은 Identity 내부 API 로 받는다.
--
-- 채우는 길은 이벤트다: member_profiles ← identity.user-created·profile-changed(identity relay 수신처 mentoring).
-- 같은 DB 를 쓰는 전환기라 처음 한 번은 사용자 읽기 모델(user_profiles)에서 복사한다(V43 과 같은 방식).
CREATE SCHEMA IF NOT EXISTS mentoring;

ALTER TABLE mentoring_threads SET SCHEMA mentoring;
ALTER TABLE mentoring_answer_images SET SCHEMA mentoring;
ALTER TABLE mentor_settings SET SCHEMA mentoring;

-- 서비스 간 FK 는 끊는다(V36·V38·V44 와 같다). 대화 → 답변 이미지처럼 같은 schema 안의 FK 는 그대로다
DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS owner_table, c.conname
        FROM pg_constraint c
        JOIN pg_class owner ON owner.oid = c.conrelid
        JOIN pg_class target ON target.oid = c.confrelid
        WHERE c.contype = 'f'
          AND (owner.relnamespace = 'mentoring'::regnamespace) <> (target.relnamespace = 'mentoring'::regnamespace)
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.owner_table, fk.conname);
    END LOOP;
END
$$;

CREATE TABLE mentoring.member_profiles (
    user_id        bigint       PRIMARY KEY,
    handle         varchar(20),
    nickname       varchar(50)  NOT NULL,
    profile_image  varchar(1024),
    status         varchar(20)  NOT NULL,
    is_mentor      boolean      NOT NULL DEFAULT false,
    wallet_address varchar(42),
    -- Identity 의 profile_version. 이보다 낮은 이벤트는 버린다
    version        bigint       NOT NULL,
    updated_at     timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_mentoring_member_profiles_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'WITHDRAWN'))
);

CREATE TABLE mentoring.member_event_inbox (
    event_id    varchar(160) PRIMARY KEY,
    event_type  varchar(80)  NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO mentoring.member_profiles (user_id, handle, nickname, profile_image, status, is_mentor, wallet_address,
                                       version)
SELECT user_id, handle, nickname, profile_image, status, is_mentor, wallet_address, version
  FROM user_profiles;

-- 서비스 계정이 이미 있으면 옮겨 온 표에도 권한을 준다(V51 과 같은 이유). 없으면 계정 스크립트가 한꺼번에 준다
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aicc_mentoring') THEN
        GRANT USAGE ON SCHEMA mentoring TO aicc_mentoring;
        GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA mentoring TO aicc_mentoring;
        GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA mentoring TO aicc_mentoring;
    END IF;
END
$$;
