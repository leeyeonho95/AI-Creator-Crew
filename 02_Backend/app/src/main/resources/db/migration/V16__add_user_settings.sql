-- 내 정보 화면(SC-27)이 요구하는 설정. 프론트 `SettingsSchema` 와 1:1 이다.
--
-- 기본값은 「가입 직후 화면이 자연스러운 값」으로 정했다. NOT NULL 로 세우므로
-- 기존 행은 DEFAULT 가 그대로 채운다 - V15 의 origin 처럼 UPDATE 를 따로 돌 필요가 없다.

ALTER TABLE users
    -- 공개 프로필 링크를 걸 수 있어야 한다. 끄는 것이 선택이다.
    ADD COLUMN public_profile boolean NOT NULL DEFAULT true,
    -- 꺼도 레이팅은 쌓인다. 이름만 순위표에서 빠진다.
    ADD COLUMN rank_visible   boolean NOT NULL DEFAULT true,
    -- artwork_generation_metadata.prompt_visibility 와 같은 표기·같은 기본값이다.
    -- 다르면 업로드 화면과 설정 화면이 서로 다른 말을 한다.
    ADD COLUMN prompt_default varchar(20) NOT NULL DEFAULT 'PRIVATE',

    -- 알림. 기본으로 끄면 멘토링 요청을 놓친다 - 72시간 만료가 있다.
    ADD COLUMN notify_mentoring_request boolean NOT NULL DEFAULT true,
    ADD COLUMN notify_mentoring_answer  boolean NOT NULL DEFAULT true,
    ADD COLUMN notify_tier_change       boolean NOT NULL DEFAULT true,
    ADD COLUMN notify_weekly_digest     boolean NOT NULL DEFAULT true,

    -- 멘토 단가와 하루 한도. 멘토가 된 뒤 정하므로 비워 둔다.
    -- is_mentor 는 V5 에 이미 있다.
    ADD COLUMN mentor_price       integer,
    ADD COLUMN mentor_daily_limit integer,

    -- 업로드 경로는 아직 없다. 그래도 컬럼은 지금 만든다 -
    -- 없으면 PATCH {profileImage: null}(사진 지우기)을 받을 자리가 없다.
    ADD COLUMN profile_image varchar(1024);

ALTER TABLE users
    ADD CONSTRAINT ck_users_prompt_default
        CHECK (prompt_default IN ('PUBLIC', 'FOR_SALE', 'PRIVATE')),
    -- 0 원 멘토링은 결제 흐름이 없다. 정했다면 1 이상이어야 한다.
    ADD CONSTRAINT ck_users_mentor_price
        CHECK (mentor_price IS NULL OR mentor_price > 0),
    ADD CONSTRAINT ck_users_mentor_daily_limit
        CHECK (mentor_daily_limit IS NULL OR mentor_daily_limit > 0);
