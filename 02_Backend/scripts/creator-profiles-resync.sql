\set ON_ERROR_STOP on
-- Artwork 창작자 읽기 모델(artwork.creator_profiles)을 app 의 사용자 읽기 모델(public.user_profiles)에 맞춘다(MSA 3b).
--
-- 언제 쓰나: 창작자 읽기 모델로 가는 이벤트가 한동안 끊겼을 때(수신처를 늦게 붙였거나, artwork 수신처가 FAILED 로
-- 닫혔거나). 이벤트는 수신처를 붙인 뒤 것만 가므로 그 사이 가입·변경한 사용자는 다음 프로필 변경 전까지 빠진다.
-- 같은 DB 를 쓰는 전환기에만 쓸 수 있는 한 번짜리 복사다 — user_profiles 가 최신이라는 전제는 app 쪽 수신이
-- 정상이어야 성립하니 먼저 identity_outbox·identity_profile_deliveries 의 app 수신처가 밀리지 않았는지 본다.
-- 버전이 더 높은 쪽만 덮으므로 여러 번 돌려도 같다. app 의 Flyway 계정으로 실행한다.
--   psql 'service=aicc_app_owner' -f creator-profiles-resync.sql
BEGIN;
INSERT INTO artwork.creator_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address,
                                      version, updated_at)
SELECT u.user_id, u.nickname, u.handle, u.profile_image, u.status, u.is_mentor, u.wallet_address, u.version, CURRENT_TIMESTAMP
  FROM public.user_profiles u
ON CONFLICT (user_id) DO UPDATE SET
    nickname = EXCLUDED.nickname,
    handle = EXCLUDED.handle,
    wallet_address = EXCLUDED.wallet_address,
    profile_image = EXCLUDED.profile_image,
    status = EXCLUDED.status,
    is_mentor = EXCLUDED.is_mentor,
    version = EXCLUDED.version,
    updated_at = CURRENT_TIMESTAMP
WHERE artwork.creator_profiles.version < EXCLUDED.version;
SELECT count(*) AS "user_profiles 에는 있고 creator_profiles 에는 없는 사용자 (0 이어야 한다)"
  FROM public.user_profiles u
 WHERE NOT EXISTS (SELECT 1 FROM artwork.creator_profiles c WHERE c.user_id = u.user_id);
COMMIT;
