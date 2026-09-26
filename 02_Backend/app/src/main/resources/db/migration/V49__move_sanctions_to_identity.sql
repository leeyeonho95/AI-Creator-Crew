-- 제재 정책을 Identity 소유로(MSA 6단계, 결정 #35).
--
-- 제재 네 단계(NORMAL·REVIEW·REWARD_BLOCKED·SUSPENDED)와 판정 기록(관리자·사유)은 계정 상태(users.status)와 다른 축이지만,
-- SUSPENDED 가 계정 정지를 부르고 보상 자격 판정이 이 기록을 본다. 정책 하나로 Identity 가 책임진다 — 기록·계정 상태
-- 변경은 Identity 의 한 트랜잭션이고, Evaluation 은 보상 자격을 Identity 내부 API 로 묻는다.
-- users 로 걸렸던 FK 는 V36 이 이미 끊었다.
ALTER TABLE public.user_sanctions SET SCHEMA identity;

-- 결정 #30 의 app → Identity 계정 상태 전달 outbox 는 제재 명령이 Identity 안에서 계정 상태까지 바꾸게 되어 쓰지 않는다.
-- 이 브랜치에서만 만든 표라 운영 데이터가 없다
DROP TABLE public.account_status_outbox;
