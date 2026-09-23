-- Artwork 전용 schema(MSA 3b단계, 상위 설계 §7·§9 단계 3).
--
-- 작품·태그·AI 분석·작품 이벤트·등록 확정 inbox 를 artwork schema 로 옮긴다. artwork-service 는 이 schema 만
-- 보고(currentSchema=artwork), 전환기의 app 은 public,identity,artwork 를 본다 — 평가·멘토링·리포트·관리자가
-- 아직 작품 표를 읽는다(4단계 이후 각 서비스의 읽기 모델로 바뀐다).
--
-- 서비스 간 FK 를 끊는다(§7). 투표·Rating·게임·생성·멘토링·열람권·검수 결정 표가 작품·태그 id 를 값으로만 가진다.
-- 작품 행은 지우지 않고 상태(WITHDRAWN)로 끝나므로 ON DELETE 동작이 빠져도 운영 흐름은 같다.
CREATE SCHEMA IF NOT EXISTS artwork;

ALTER TABLE artworks SET SCHEMA artwork;
ALTER TABLE artwork_generation_metadata SET SCHEMA artwork;
ALTER TABLE tags SET SCHEMA artwork;
ALTER TABLE artwork_tags SET SCHEMA artwork;
ALTER TABLE ai_analysis_jobs SET SCHEMA artwork;
ALTER TABLE ai_analysis_job_tags SET SCHEMA artwork;
ALTER TABLE artwork_registration_inbox SET SCHEMA artwork;
ALTER TABLE artwork_outbox SET SCHEMA artwork;
ALTER TABLE artwork_event_state SET SCHEMA artwork;

-- V37 의 이벤트 함수. 표 이름을 schema 없이 쓰므로 어느 세션(search_path)에서 불려도 artwork 를 보게 고정한다
ALTER FUNCTION artwork_event_snapshot(bigint) SET SCHEMA artwork;
ALTER FUNCTION artwork_event_sync(bigint) SET SCHEMA artwork;
ALTER FUNCTION artwork_event_touch() SET SCHEMA artwork;
ALTER FUNCTION artwork_event_touch_tag() SET SCHEMA artwork;
ALTER FUNCTION artwork.artwork_event_snapshot(bigint) SET search_path = artwork, pg_catalog;
ALTER FUNCTION artwork.artwork_event_sync(bigint) SET search_path = artwork, pg_catalog;
ALTER FUNCTION artwork.artwork_event_touch() SET search_path = artwork, pg_catalog;
ALTER FUNCTION artwork.artwork_event_touch_tag() SET search_path = artwork, pg_catalog;

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS owner_table, c.conname
        FROM pg_constraint c
        JOIN pg_class target ON target.oid = c.confrelid
        WHERE c.contype = 'f'
          AND target.relnamespace = 'artwork'::regnamespace
          AND c.connamespace <> 'artwork'::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.owner_table, fk.conname);
    END LOOP;
END
$$;

-- 창작자 공개 프로필 읽기 모델(상위 설계 §4.2 "creator 공개 프로필 read model"). 갤러리·작품 상세가 창작자
-- 이름·사진·멘토 표시를 여기서 읽는다. Identity 이벤트로 채우는 방식은 public.user_profiles(V33)와 같다 —
-- 같은 app 안이면 기록 트랜잭션에서 바로(LocalIdentityEventSink), 떨어져 있으면 relay 가 보낸다.
CREATE TABLE artwork.creator_profiles (
    user_id        bigint       PRIMARY KEY,
    nickname       varchar(50)  NOT NULL,
    profile_image  varchar(1024),
    status         varchar(20)  NOT NULL,
    is_mentor      boolean      NOT NULL DEFAULT false,
    -- Identity 의 profile_version. 이보다 낮은 이벤트는 버린다
    version        bigint       NOT NULL,
    updated_at     timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_creator_profiles_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'WITHDRAWN'))
);

CREATE TABLE artwork.creator_event_inbox (
    event_id    varchar(160) PRIMARY KEY,
    event_type  varchar(80)  NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 같은 DB 를 쓰는 전환기라서 가능한 한 번짜리 복사다. 이 뒤의 변경은 이벤트로 온다
INSERT INTO artwork.creator_profiles (user_id, nickname, profile_image, status, is_mentor, version)
SELECT user_id, nickname, profile_image, status, is_mentor, version
FROM user_profiles;
