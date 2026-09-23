-- Identity 전용 schema(MSA 2b단계, 상위 설계 §7, Identity 문서 §4).
--
-- users·auth_identities·identity_outbox 를 identity schema 로 옮긴다. 같은 Postgres 안에서 서비스별 schema 를
-- 나누고, 다른 서비스는 이 schema 를 읽지 않는다(사용자 읽기 모델 user_profiles 는 public 에 남는다).
-- 실행 파일은 JDBC currentSchema 로 찾는다: app 은 public,identity(전환기 — Identity 모듈을 함께 싣는다),
-- identity-service 는 identity. JPA 엔티티는 schema 를 적는다.
--
-- 서비스 간 FK 를 끊는다(상위 설계 §7 "서비스 간 FK 를 만들지 않는다"). 작품·투표·게임·생성·멘토링·리포트·
-- 관리자 표가 사용자 id 를 값으로만 가진다. auth_identities → users 는 같은 서비스라 남는다.
-- 사용자 행은 지우지 않고 상태(WITHDRAWN)로 끝나므로 ON DELETE 동작이 빠져도 운영 흐름은 같다.
CREATE SCHEMA IF NOT EXISTS identity;

ALTER TABLE users SET SCHEMA identity;
ALTER TABLE auth_identities SET SCHEMA identity;
ALTER TABLE identity_outbox SET SCHEMA identity;

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS owner_table, c.conname
        FROM pg_constraint c
        WHERE c.contype = 'f'
          AND c.confrelid = 'identity.users'::regclass
          AND c.connamespace <> 'identity'::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.owner_table, fk.conname);
    END LOOP;
END
$$;
