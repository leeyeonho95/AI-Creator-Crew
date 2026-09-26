-- 멘토 설정을 Mentoring 소유 표로 옮긴다(MSA 2b단계, Identity 문서 D21).
--
-- mentor_price·mentor_daily_limit·mentor_opted_out 은 users 에 있었지만 사용자 계정이 아니라 멘토링 업무의
-- 값이다. Identity 밖 코드가 이 값을 읽으려고 users 를 JOIN 하던 것을 끊는다. is_mentor(수동 부여 표시)는
-- 공개 프로필 필드라 Identity 에 남긴다.
--
-- users 의 옛 열은 지우지 않는다 — 이미 적용된 DB 와의 호환과 되돌리기를 위해서다. 이 migration 뒤로는
-- 읽지도 쓰지도 않는다. Identity DB 분리 때 함께 지운다.
CREATE TABLE mentor_settings (
    user_id     bigint      PRIMARY KEY,
    price       integer,
    daily_limit integer,
    opted_out   boolean     NOT NULL DEFAULT false,
    updated_at  timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_mentor_settings_price CHECK (price IS NULL OR price > 0),
    CONSTRAINT ck_mentor_settings_daily_limit CHECK (daily_limit IS NULL OR daily_limit > 0)
);

-- V24 가 모든 사용자의 가격을 채웠으므로 모두 옮긴다. 행이 없는 사용자는 기본값(MentoringPolicy)으로 읽는다
INSERT INTO mentor_settings (user_id, price, daily_limit, opted_out)
SELECT id, mentor_price, mentor_daily_limit, mentor_opted_out FROM users;
