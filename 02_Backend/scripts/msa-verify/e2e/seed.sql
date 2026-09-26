-- 원격 모드 스택 검증용 합성 데이터 (로컬 전용).
\set ON_ERROR_STOP on
BEGIN;
-- 작품 표는 artwork(V38), 투표·Rating 표는 evaluation(V42), 멘토링 표는 mentoring(V53) schema 에 있다. app 과 같은 검색 경로로 이름만 쓴다
SET LOCAL search_path = public, identity, artwork, evaluation, studio, mentoring;
-- 창작자(지갑 있음)·요청자
-- Identity 표는 identity schema 에 있다(V36). SQL 로 넣은 사용자는 이벤트가 없으니 읽기 모델에도 직접 넣는다
INSERT INTO identity.users (nickname, wallet_address) VALUES ('e2e-creator', '0xc0000000000000000000000000000000000000c1');
INSERT INTO identity.users (nickname, wallet_address) VALUES ('e2e-asker', '0xa0000000000000000000000000000000000000a1');
INSERT INTO user_profiles (user_id, nickname, handle, profile_image, status, is_mentor, wallet_address, version, created_at)
SELECT id, nickname, handle, profile_image, status, is_mentor, wallet_address, profile_version, created_at
  FROM identity.users WHERE nickname IN ('e2e-creator', 'e2e-asker');
INSERT INTO artwork.creator_profiles (user_id, nickname, profile_image, status, is_mentor, version)
SELECT id, nickname, profile_image, status, is_mentor, profile_version
  FROM identity.users WHERE nickname IN ('e2e-creator', 'e2e-asker');
-- Evaluation 회원 읽기 모델(V43). 요약·창작자 조회가 이 표와 JOIN 하므로 없으면 seed 작품이 완료 화면·랭킹에서 빠진다
INSERT INTO evaluation.member_profiles (user_id, nickname, profile_image, status, is_mentor, wallet_address, version)
SELECT id, nickname, profile_image, status, is_mentor, wallet_address, profile_version
  FROM identity.users WHERE nickname IN ('e2e-creator', 'e2e-asker');
-- Mentoring 회원 읽기 모델(V53). 요청함·대화가 이 표와 JOIN 하므로 없으면 seed 대화가 빠진다.
-- 검색 경로에서 evaluation.member_profiles 가 앞이라 schema 를 붙인다
INSERT INTO mentoring.member_profiles (user_id, handle, nickname, profile_image, status, is_mentor, wallet_address, version)
SELECT id, handle, nickname, profile_image, status, is_mentor, wallet_address, profile_version
  FROM identity.users WHERE nickname IN ('e2e-creator', 'e2e-asker');

-- 투표 후보: 창작자의 ACTIVE 작품 4개, 첫 STYLE 태그
INSERT INTO artworks (creator_id, title, status, origin, hidden, image_object_key, image_content_type,
        image_size_bytes, image_width, image_height, image_sha256_hash, upload_expires_at, upload_completed_at)
SELECT u.id, 'e2e vote ' || g, 'ACTIVE', 'UPLOADED', false, 'works/e2e/vote-' || g || '.png', 'image/png',
       2048, 1024, 1024, repeat(to_hex(g), 64 / length(to_hex(g))), now() + interval '15 minutes', now()
  FROM identity.users u, generate_series(1, 4) g WHERE u.nickname = 'e2e-creator';
INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
SELECT a.id, (SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1), true, 'USER'
  FROM artworks a WHERE a.title LIKE 'e2e vote %';
INSERT INTO artwork_ratings (artwork_id, rating_milli, wins, losses, comparison_count, algorithm_version)
SELECT a.id, 1500000, 0, 0, 0, 1 FROM artworks a WHERE a.title LIKE 'e2e vote %';

-- 작품 등록 대상: AI 분석 성공·검수 통과·AI 대표 화풍 1개·이미지 keccak 해시 기록
INSERT INTO artworks (creator_id, title, status, origin, hidden, image_object_key, image_content_type,
        image_size_bytes, image_width, image_height, image_sha256_hash, image_keccak256_hash,
        upload_expires_at, upload_completed_at)
SELECT u.id, 'e2e register', 'ACTIVE', 'UPLOADED', false, 'works/e2e/register.png', 'image/png',
       2048, 1024, 1024, repeat('ab', 32), repeat('cd', 32), now() + interval '15 minutes', now()
  FROM identity.users u WHERE u.nickname = 'e2e-creator';
INSERT INTO artwork_tags (artwork_id, tag_id, primary_style, source)
SELECT a.id, (SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1), true, 'AI'
  FROM artworks a WHERE a.title = 'e2e register';
INSERT INTO ai_analysis_jobs (artwork_id, revision, request_id, status, tagging_status, moderation_status,
        moderation_decision, mock_result, response_payload, completed_at)
SELECT a.id, 1, gen_random_uuid(), 'SUCCEEDED', 'ok', 'ok', 'allow', false, '{}'::jsonb, now()
  FROM artworks a WHERE a.title = 'e2e register';

-- 멘토링: 답변됨·예치 번호 있음·지급 해시 없음 → app reconciler 가 지급 의도를 보낸다
INSERT INTO mentoring_threads (asker_id, mentor_id, style_tag_id, question, price, status, asked_at, expires_at,
        answered_at, answer_text, escrow_request_id, escrow_tx_hash)
SELECT asker.id, mentor.id, (SELECT id FROM tags WHERE category = 'STYLE' ORDER BY id LIMIT 1), 'e2e 질문', 30,
       'ANSWERED', now() - interval '1 hour', now() + interval '71 hours', now(), 'e2e 답변', 5,
       '0x' || repeat('e', 64)
  FROM identity.users asker, identity.users mentor WHERE asker.nickname = 'e2e-asker' AND mentor.nickname = 'e2e-creator';
SELECT id, title FROM artworks WHERE title LIKE 'e2e%' ORDER BY id;
COMMIT;
