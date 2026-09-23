-- 투표·게임 보상 요청을 Blockchain Service 에 넘겼는지 기록한다(MSA 1단계, 이슈 3).
--
-- 원격 모드에서는 보상 요청이 HTTP 한 번이다. 그 호출이 연결 실패·timeout 으로 끝나면 모놀리스와 달리
-- 우리 DB 에 아무 흔적이 없어 보상이 사라졌다. 이 열이 비어 있는 청구를 reconciler 가 같은 claimId 로
-- 다시 보낸다. claimId 가 Blockchain Service 와 체인 양쪽의 멱등키라 두 번 가도 한 번만 지급된다.
--
-- 값이 들어가는 경우: Blockchain Service 가 요청을 받았다(상태 무관), 영구 거절(400·409), 지갑 없음,
-- 제재로 보류, 사용자 비활성. 즉 "더 보낼 일이 없다".
ALTER TABLE play_sessions ADD COLUMN reward_dispatched_at timestamptz;
ALTER TABLE game_sessions ADD COLUMN reward_dispatched_at timestamptz;

-- 이미 있는 청구는 보낸 것으로 본다. 모놀리스 시절 청구는 app DB 의 blockchain_requests 에 있고
-- 이관 스크립트로 옮긴다. 여기서 다시 보내면 Blockchain DB 에 같은 청구가 이관 전 새로 생긴다.
UPDATE play_sessions SET reward_dispatched_at = COALESCE(finished_at, updated_at)
 WHERE reward_claim_id IS NOT NULL;
UPDATE game_sessions SET reward_dispatched_at = finished_at
 WHERE reward_claim_id IS NOT NULL;

CREATE INDEX idx_play_sessions_reward_undispatched
    ON play_sessions (reward_claim_id)
    WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NULL;
CREATE INDEX idx_game_sessions_reward_undispatched
    ON game_sessions (reward_claim_id)
    WHERE reward_claim_id IS NOT NULL AND reward_dispatched_at IS NULL;
