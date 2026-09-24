-- 테스트 전용. 운영 DB 에는 적용되지 않는다(src/test/resources).
--
-- 운영에서는 Identity 이벤트가 user_profiles(V33)·artwork.creator_profiles(V38)·evaluation.member_profiles(V43)·mentoring.member_profiles(V53)를 채운다. 많은 테스트가 사용자를 users 에
-- 바로 넣고 곧바로 작품·랭킹·멘토링을 조회하므로, 테스트 DB 에서는 "이벤트가 이미 도착한 상태"를 이 트리거로
-- 흉내 낸다. 전달 경로 자체는 UserProfileReadModelTests 가 트리거와 무관하게 본다(수신부가 버전으로 판정).
CREATE OR REPLACE FUNCTION test_mirror_user_profile() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        DELETE FROM user_profiles WHERE user_id = OLD.id;
        DELETE FROM artwork.creator_profiles WHERE user_id = OLD.id;
        DELETE FROM evaluation.member_profiles WHERE user_id = OLD.id;
        DELETE FROM mentoring.member_profiles WHERE user_id = OLD.id;
        RETURN OLD;
    END IF;
    INSERT INTO evaluation.member_profiles (user_id, nickname, profile_image, status, is_mentor, wallet_address, version,
                                           updated_at)
    VALUES (NEW.id, NEW.nickname, NEW.profile_image, NEW.status, NEW.is_mentor, NEW.wallet_address, NEW.profile_version,
            CURRENT_TIMESTAMP)
    ON CONFLICT (user_id) DO UPDATE SET
        nickname = EXCLUDED.nickname,
        profile_image = EXCLUDED.profile_image,
        status = EXCLUDED.status,
        is_mentor = EXCLUDED.is_mentor,
        wallet_address = EXCLUDED.wallet_address,
        version = GREATEST(evaluation.member_profiles.version, EXCLUDED.version),
        updated_at = CURRENT_TIMESTAMP;
    INSERT INTO mentoring.member_profiles (user_id, handle, nickname, profile_image, status, is_mentor, wallet_address,
                                           version, updated_at)
    VALUES (NEW.id, NEW.handle, NEW.nickname, NEW.profile_image, NEW.status, NEW.is_mentor, NEW.wallet_address,
            NEW.profile_version, CURRENT_TIMESTAMP)
    ON CONFLICT (user_id) DO UPDATE SET
        handle = EXCLUDED.handle,
        nickname = EXCLUDED.nickname,
        profile_image = EXCLUDED.profile_image,
        status = EXCLUDED.status,
        is_mentor = EXCLUDED.is_mentor,
        wallet_address = EXCLUDED.wallet_address,
        version = GREATEST(mentoring.member_profiles.version, EXCLUDED.version),
        updated_at = CURRENT_TIMESTAMP;
    INSERT INTO artwork.creator_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address,
                                          version, updated_at)
    VALUES (NEW.id, NEW.nickname, NEW.handle, NEW.profile_image, NEW.status, NEW.is_mentor, NEW.wallet_address,
            NEW.profile_version, CURRENT_TIMESTAMP)
    ON CONFLICT (user_id) DO UPDATE SET
        nickname = EXCLUDED.nickname,
        handle = EXCLUDED.handle,
        wallet_address = EXCLUDED.wallet_address,
        profile_image = EXCLUDED.profile_image,
        status = EXCLUDED.status,
        is_mentor = EXCLUDED.is_mentor,
        version = GREATEST(artwork.creator_profiles.version, EXCLUDED.version),
        updated_at = CURRENT_TIMESTAMP;
    INSERT INTO user_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address,
                               version, created_at, updated_at)
    VALUES (NEW.id, NEW.nickname, NEW.handle, NEW.profile_image, NEW.status, NEW.is_mentor, NEW.wallet_address,
            NEW.profile_version, NEW.created_at, CURRENT_TIMESTAMP)
    ON CONFLICT (user_id) DO UPDATE SET
        nickname = EXCLUDED.nickname,
        handle = EXCLUDED.handle,
        profile_image = EXCLUDED.profile_image,
        status = EXCLUDED.status,
        is_mentor = EXCLUDED.is_mentor,
        wallet_address = EXCLUDED.wallet_address,
        version = GREATEST(user_profiles.version, EXCLUDED.version),
        updated_at = CURRENT_TIMESTAMP;
    RETURN NEW;
END
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS test_mirror_user_profile ON users;
CREATE TRIGGER test_mirror_user_profile
    AFTER INSERT OR UPDATE OR DELETE ON users
    FOR EACH ROW EXECUTE FUNCTION test_mirror_user_profile();
