-- 사용자 프로필 이벤트의 순서 번호(MSA 2b단계).
--
-- 전에는 profile-changed 의 버전으로 JPA 의 users.version(@Version)을 썼다. 그런데 사진은 raw SQL 로 바꾸므로
-- 버전을 맞추려면 raw SQL 이 @Version 을 올려야 했고, 그러면 같은 사용자의 닉네임 변경·관리자 정지(JPA)와
-- 낙관적 잠금이 부딪혀 500 이 났다(2a 검증에서 재현). 이벤트 순서는 이 열로 따로 센다 — JPA 는 이 열을 모른다.
-- Identity 가 profile-changed 를 남길 때마다 같은 트랜잭션에서 1 씩 올린다.
ALTER TABLE users ADD COLUMN profile_version bigint NOT NULL DEFAULT 0;

-- 읽기 모델(V33)은 users.version 으로 채웠다. 같은 값에서 이어 가야 새 이벤트가 옛 값을 이긴다
UPDATE users SET profile_version = version;

-- relay 는 종류별로 가져간다(가입 보상 / 읽기 모델). 한쪽이 밀려도 다른 쪽 조회가 그 행들을 훑지 않게 한다
CREATE INDEX idx_identity_outbox_pending_type
    ON identity_outbox (event_type, next_attempt_at, id)
    WHERE status = 'PENDING';
