-- Evaluation 전용 schema(MSA 4단계, 상위 설계 §4.3·§7·§9 단계 4).
--
-- 투표 세션·투표·Rating·Rating 이력·게임 세션과 두 시퀀스를 evaluation schema 로 옮긴다. evaluation-service 는 이
-- schema 만 보고(currentSchema=evaluation), 전환기의 app 은 public,identity,artwork,evaluation 을 본다 — 멘토·프로필·
-- 리포트·관리자·토큰 내역이 아직 이 표들을 읽는다(6단계에서 내부 API·이벤트로 바꾼다).
--
-- 서비스 간 FK 는 V36·V38 에서 이미 끊었다. 남은 FK(votes → play_sessions, rating_history → votes)는 같은 schema 로
-- 함께 옮기므로 그대로다. 다른 schema 에서 이 표들로 걸린 FK 가 있으면 끊는다(지금은 없다).
CREATE SCHEMA IF NOT EXISTS evaluation;

ALTER TABLE play_sessions SET SCHEMA evaluation;
ALTER TABLE votes SET SCHEMA evaluation;
ALTER TABLE artwork_ratings SET SCHEMA evaluation;
ALTER TABLE rating_history SET SCHEMA evaluation;
ALTER TABLE game_sessions SET SCHEMA evaluation;
-- 보상 청구 번호는 play_sessions·game_sessions 가 같이 쓴다(D16). 투표 처리 순번은 votes 가 쓴다
ALTER SEQUENCE reward_claim_id_seq SET SCHEMA evaluation;
ALTER SEQUENCE vote_processing_seq SET SCHEMA evaluation;

DO $$
DECLARE
    fk record;
BEGIN
    FOR fk IN
        SELECT c.conrelid::regclass AS owner_table, c.conname
        FROM pg_constraint c
        JOIN pg_class target ON target.oid = c.confrelid
        WHERE c.contype = 'f'
          AND target.relnamespace = 'evaluation'::regnamespace
          AND c.connamespace <> 'evaluation'::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.owner_table, fk.conname);
    END LOOP;
END
$$;
