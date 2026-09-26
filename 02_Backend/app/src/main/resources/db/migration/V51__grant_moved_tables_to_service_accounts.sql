-- 다른 schema 에서 옮겨 온 표에 서비스 전용 계정 권한을 붙인다(결정 #31·#34·#35·#36 후속, 6단계 검증 🔴).
--
-- 계정 스크립트(scripts/*-db-account.psql)의 GRANT ... ON ALL TABLES 는 실행한 시점에 있던 표에만 붙고, ALTER DEFAULT
-- PRIVILEGES 는 새로 만든 표에만 붙는다. SET SCHEMA 로 들어온 표(V48 검수 결정, V49 제재, V50 열람권)는 둘 다 받지 못해
-- 계정 스크립트를 이미 돌린 환경에서 서비스가 permission denied 를 받는다. 계정이 있을 때만 준다 — 계정이 아직 없는
-- 환경(테스트·새 DB)은 나중에 스크립트가 한꺼번에 준다. 여러 번 실행해도 결과가 같다.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aicc_artwork') THEN
        GRANT SELECT, INSERT, UPDATE, DELETE ON artwork.artwork_review_decisions TO aicc_artwork;
        GRANT SELECT, INSERT, UPDATE, DELETE ON artwork.prompt_unlocks TO aicc_artwork;
        GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA artwork TO aicc_artwork;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'aicc_identity') THEN
        GRANT SELECT, INSERT, UPDATE ON identity.user_sanctions TO aicc_identity;
    END IF;
END
$$;
