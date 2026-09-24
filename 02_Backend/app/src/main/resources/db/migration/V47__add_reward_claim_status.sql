-- 투표·게임 보상 청구의 결과 상태(MSA 6단계, 결정 #33).
--
-- 지금까지는 reward_dispatched_at 하나로 "넘겼다"만 적어서 제재 보류·지갑 없음·거절도 전송 성공과 구별되지 않았다.
-- 청구마다 결과를 남기고, 일시 장애는 시도 횟수·다음 시각으로 간격을 늘려 다시 보내며, 한도를 넘거나 영구히 거절되면
-- FAILED 로 닫아 운영 재처리 목록에 올린다.
--
--   PENDING           아직 Blockchain Service 에 넘기지 못했다(재전송 대상)
--   DELIVERED         넘겼다. 이후 확정·거절은 Blockchain Service 의 요청 상태가 정본이다
--   WITHHELD_SANCTION 제재(보상 차단)로 보내지 않았다. 제재가 풀려도 자동으로 보내지 않는다
--   WALLET_NOT_LINKED 지갑이 없어 보내지 않았다
--   INACTIVE_MEMBER   정지·탈퇴 계정이라 보내지 않았다
--   FAILED            영구 거절(입력 오류·같은 청구 ID 에 다른 값)이거나 재시도 한도를 넘었다. 관리자가 다시 보낼 수 있다
--
-- PENDING 밖으로 나간 상태는 끝난 상태다. reward_dispatched_at 은 끝난 시각으로 계속 채운다(옛 조회와 호환).
ALTER TABLE evaluation.play_sessions
    ADD COLUMN reward_status          varchar(20)  NOT NULL DEFAULT 'PENDING',
    ADD COLUMN reward_attempts        integer      NOT NULL DEFAULT 0,
    ADD COLUMN reward_next_attempt_at timestamptz,
    ADD COLUMN reward_last_error      varchar(500);

ALTER TABLE evaluation.game_sessions
    ADD COLUMN reward_status          varchar(20)  NOT NULL DEFAULT 'PENDING',
    ADD COLUMN reward_attempts        integer      NOT NULL DEFAULT 0,
    ADD COLUMN reward_next_attempt_at timestamptz,
    ADD COLUMN reward_last_error      varchar(500);

-- 옛 행은 넘긴 것과 안 넘긴 것만 안다. 제재 보류·지갑 없음이었던 옛 행도 DELIVERED 로 남는다(구별할 기록이 없었다)
UPDATE evaluation.play_sessions SET reward_status = 'DELIVERED'
 WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NOT NULL;
UPDATE evaluation.game_sessions SET reward_status = 'DELIVERED'
 WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NOT NULL;

ALTER TABLE evaluation.play_sessions ADD CONSTRAINT ck_play_sessions_reward_status CHECK (reward_status IN
    ('PENDING', 'DELIVERED', 'WITHHELD_SANCTION', 'WALLET_NOT_LINKED', 'INACTIVE_MEMBER', 'FAILED'));
ALTER TABLE evaluation.game_sessions ADD CONSTRAINT ck_game_sessions_reward_status CHECK (reward_status IN
    ('PENDING', 'DELIVERED', 'WITHHELD_SANCTION', 'WALLET_NOT_LINKED', 'INACTIVE_MEMBER', 'FAILED'));
ALTER TABLE evaluation.play_sessions ADD CONSTRAINT ck_play_sessions_reward_attempts CHECK (reward_attempts >= 0);
ALTER TABLE evaluation.game_sessions ADD CONSTRAINT ck_game_sessions_reward_attempts CHECK (reward_attempts >= 0);

-- 운영 재처리 목록
CREATE INDEX idx_play_sessions_reward_failed ON evaluation.play_sessions (reward_claim_id)
    WHERE reward_status = 'FAILED';
CREATE INDEX idx_game_sessions_reward_failed ON evaluation.game_sessions (reward_claim_id)
    WHERE reward_status = 'FAILED';
