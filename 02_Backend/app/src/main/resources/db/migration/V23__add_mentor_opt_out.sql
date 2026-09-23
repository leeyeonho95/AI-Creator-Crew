-- 멘토 자격은 신청이 아니라 **조건을 채우면 열린다**(명세 §6.4, 설정 화면 문구).
--
-- 그런데 그 조건을 판정해서 users.is_mentor 를 켜주는 코드가 어디에도 없었다.
-- 기본값이 false 라 아무도 멘토가 아니고, 멘토 찾기가 늘 비어 있었다.
--
-- 그래서 판정을 뒤집는다. **자격이 있으면 멘토**이고, is_mentor 로 켜는 것이 아니라
-- 여기 이 칸으로 끈다. 명세의 「자격이 있어도 안 할 수 있다」가 그대로 살아난다.
--
--   전   is_mentor = true            ← 켜주는 코드가 없어 늘 false
--   후   자격 있음 AND NOT 껐음       ← 자격은 계산으로 나오고, 끄는 것만 저장한다
--
-- is_mentor 는 **그대로 둔다.** 지우면 그 칸을 읽는 곳을 한 번에 다 고쳐야 하고,
-- 과거에 켜 둔 사람의 뜻도 사라진다. 추가만 하는 것이 팀 규칙이기도 하다.

ALTER TABLE users
    ADD COLUMN mentor_opted_out boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN users.mentor_opted_out IS
    '멘토링을 받지 않겠다고 끈 사람. 자격은 계산으로 나오므로 켜는 칸은 없다';
