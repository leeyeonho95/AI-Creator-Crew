-- Studio 전용 schema(MSA 5단계, 상위 설계 §4.5·§7·§9 단계 5).
--
-- 생성 모델과 생성 잡을 studio schema 로 옮긴다. studio-service 는 이 schema 만 보고(currentSchema=studio), 전환기의
-- app 은 public,identity,artwork,evaluation,studio 를 본다 — 토큰 내역(JdbcMyWalletQuery)과 관리자 대시보드가 아직
-- 잡 표를 읽는다(6단계에서 내부 API 로 바꾼다).
--
-- 서비스 간 FK(잡 → users, 잡 → artworks)는 V36·V38 에서 이미 끊었다. 잡 → 모델 FK 는 같은 schema 로 함께 옮기므로
-- 그대로다. id 의 identity 시퀀스는 표에 딸려 있어 표와 함께 옮겨진다.
CREATE SCHEMA IF NOT EXISTS studio;

ALTER TABLE studio_models SET SCHEMA studio;
ALTER TABLE studio_generate_jobs SET SCHEMA studio;

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS owner_table, c.conname
        FROM pg_constraint c
        JOIN pg_class target ON target.oid = c.confrelid
        WHERE c.contype = 'f'
          AND target.relnamespace = 'studio'::regnamespace
          AND c.connamespace <> 'studio'::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.owner_table, fk.conname);
    END LOOP;
END
$$;
