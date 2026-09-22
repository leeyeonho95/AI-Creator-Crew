-- 생성 소각의 영수증을 잡에 붙인다.
--
-- settled_at 은 V14 부터 있었지만 그걸 채우는 경로가 없었다. 화면은 소각 뒤
-- POST /api/studio/jobs/{id}/settle 을 부르는데 서버에 그 엔드포인트가 없어서
-- 404 였고, 그래서 토큰은 체인에서 빠져나갔는데 홀드는 30분 동안 그대로 잡혀
-- 잔액이 두 번 깎여 보였다.
--
-- 영수증 해시를 남기는 이유는 둘이다.
--   1. 같은 영수증으로 두 잡을 닫지 못하게 막는다 (아래 유니크 인덱스)
--   2. 나중에 장부가 어긋났을 때 체인에서 되짚을 수 있다
--
-- 추가만 한다. 기존 행은 NULL 이고 그건 「아직 정산 안 됨」으로 읽힌다.

ALTER TABLE studio_generate_jobs
    ADD COLUMN settle_tx_hash varchar(66);

COMMENT ON COLUMN studio_generate_jobs.settle_tx_hash IS
    'CrewToken.spend() 소각 트랜잭션 해시. 0x + 64 hex = 66자';

-- 한 영수증은 한 잡만 닫는다. 없으면 같은 txHash 를 여러 번 보내 홀드를
-- 공짜로 풀 수 있다 — 소각은 한 번인데 잡은 여러 개가 닫힌다.
-- 부분 인덱스라 아직 정산 안 된 행(NULL)은 서로 부딪히지 않는다.
CREATE UNIQUE INDEX uk_studio_jobs_settle_tx_hash
    ON studio_generate_jobs (settle_tx_hash)
    WHERE settle_tx_hash IS NOT NULL;
