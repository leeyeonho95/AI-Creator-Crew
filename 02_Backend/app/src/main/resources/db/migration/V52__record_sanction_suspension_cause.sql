-- 제재가 계정을 정지시켰는지 적는다(결정 #35 보강, 2026-09-24).
--
-- 계정 정지는 두 길로 걸린다 — 제재 정책(SUSPENDED 단계)과 Identity 계정 상태 명령(POST /internal/v1/users/{id}/status).
-- 제재 단계를 SUSPENDED 에서 다른 단계로 내릴 때, 제재가 건 정지만 풀어야 한다. 다른 길로 정지된 계정까지 풀면 안 된다.
-- 그래서 "이 제재가 ACTIVE 계정을 정지시켰다"를 제재 행에 남기고, 그 표시가 있을 때만 계정을 되살린다.
ALTER TABLE identity.user_sanctions
    ADD COLUMN account_suspended_by_sanction boolean NOT NULL DEFAULT false;

-- 옛 행: 지금까지 SUSPENDED 단계는 늘 계정을 정지시켰고(이미 정지였던 계정은 그대로), 계정 상태 명령 경로는 쓰이지 않았다.
-- 단계가 SUSPENDED 이고 계정도 정지 상태인 행을 제재가 건 정지로 본다.
UPDATE identity.user_sanctions sanction
   SET account_suspended_by_sanction = true
  FROM identity.users account
 WHERE account.id = sanction.user_id
   AND sanction.status = 'SUSPENDED'
   AND account.status = 'SUSPENDED';
