-- 스튜디오 생성 정산 — 소각 트랜잭션 해시
--
-- `POST /api/studio/jobs/{jobId}/settle` 이 받는 값이다. 개인키가 서버에 없으므로
-- (CLAUDE.md 규칙 2) 사용자가 MetaMask 로 `CrewToken.spend()` 를 서명하고, 화면이
-- 그 해시를 보고한다. 서버는 영수증을 확인하고 홀드를 소비로 확정한다.
--
-- **왜 체인만 봐서는 안 되는가.** `event Spent(address from, uint256 amount, bytes32 reason)`
-- 에 요청 식별자가 없다. 같은 사람이 3T 를 두 번 태웠을 때 어느 소각이 어느 생성 건인지
-- 체인에는 적혀 있지 않다. 그래서 화면이 jobId 와 짝지어 보고한다.

ALTER TABLE studio_generate_jobs
    ADD COLUMN settle_tx_hash varchar(66);

-- **같은 해시를 두 번 쓰지 못하게 한다.** 이것이 이 마이그레이션의 핵심이다.
--
-- 없으면 3T 한 번 태우고 생성 열 건을 정산할 수 있다. 애플리케이션에서 먼저 확인하더라도
-- 두 탭에서 동시에 누르면 둘 다 「없음」을 보고 통과한다 — 마지막 방어선은 DB 여야 한다.
--
-- 부분 인덱스인 이유는 아직 정산하지 않은 잡이 대부분이고 그것들은 전부 NULL 이기 때문이다.
-- 일반 유니크로 두면 NULL 이 서로 다르게 취급돼 동작은 하지만, 인덱스가 쓸데없이 커진다.
CREATE UNIQUE INDEX uk_studio_generate_jobs_settle_tx
    ON studio_generate_jobs (settle_tx_hash)
    WHERE settle_tx_hash IS NOT NULL;

-- 해시 모양을 못 박는다. 0x + 64 자리 16진수다.
--
-- 소문자만 받는다. 같은 트랜잭션을 대소문자만 바꿔 보내면 위 유니크 인덱스를 피해
-- 두 번 정산된다 — 저장 전에 애플리케이션이 내리지만 여기서도 막는다.
ALTER TABLE studio_generate_jobs
    ADD CONSTRAINT ck_studio_generate_jobs_settle_tx_hash CHECK (
        settle_tx_hash IS NULL OR settle_tx_hash ~ '^0x[0-9a-f]{64}$'
    );

-- 정산됐으면 근거가 있어야 한다. 반대는 허용한다 — **그 자리가 PENDING 이다.**
--
--   해시 없음 · settled_at 없음   아직 보고하지 않았다
--   해시 있음 · settled_at 없음   보고는 받았고 영수증을 기다린다 (PENDING)
--   해시 있음 · settled_at 있음   확정 (CONFIRMED)
--
-- 보고 즉시 해시를 적는 이유는 **그 순간 그 해시를 이 잡이 가져가야** 하기 때문이다.
-- 확정될 때까지 비워 두면, 같은 해시를 다른 잡에도 보고해 둘 다 통과시킬 수 있다.
ALTER TABLE studio_generate_jobs
    ADD CONSTRAINT ck_studio_generate_jobs_settled_pair CHECK (
        settled_at IS NULL OR settle_tx_hash IS NOT NULL
    );

COMMENT ON COLUMN studio_generate_jobs.settle_tx_hash IS
    'CrewToken.spend() 소각 트랜잭션 해시. 사용자가 서명하고 화면이 보고한다. 재사용 불가';
