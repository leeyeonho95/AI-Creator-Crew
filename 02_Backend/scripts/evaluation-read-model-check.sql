\set ON_ERROR_STOP on
-- Evaluation 읽기 모델(V43)을 원본 표와 대조한다(MSA 4단계 "후보 read model 을 먼저 구성하고 기존 DB 결과와 대조").
-- 같은 DB 를 쓰는 전환기에만 쓸 수 있다. 읽기만 한다. 모든 줄이 0 이면 맞다.
-- 작품 이벤트는 relay 주기(기본 2초)만큼 늦으니, 방금 바뀐 작품은 몇 초 뒤 다시 본다.
--   psql 'service=aicc_app_owner' -f evaluation-read-model-check.sql
WITH source AS (
    SELECT a.id, a.creator_id, a.status, a.hidden, a.title,
           (SELECT t.tag_id FROM artwork.artwork_tags t
             WHERE t.artwork_id = a.id AND t.primary_style ORDER BY t.tag_id LIMIT 1) AS primary_style_id
      FROM artwork.artworks a
     WHERE a.status = 'ACTIVE' OR EXISTS (SELECT 1 FROM artwork.artwork_event_state s
                                           WHERE s.artwork_id = a.id AND s.version > 0)
)
SELECT '공개(또는 공개됐던) 작품인데 후보 읽기 모델에 없음' AS "검사", count(*) AS "어긋남"
  FROM source s
 WHERE NOT EXISTS (SELECT 1 FROM evaluation.candidate_artworks c WHERE c.artwork_id = s.id)
UNION ALL
-- 비공개에서 비공개로의 변화(철회된 작품의 제목 변경 등)는 이벤트가 나가지 않는다(V37). 어느 한쪽이 공개일 때만 본다
SELECT '상태·숨김·대표 화풍·제목·창작자가 다름(공개 작품)', count(*)
  FROM source s
  JOIN evaluation.candidate_artworks c ON c.artwork_id = s.id
 WHERE (s.status = 'ACTIVE' OR c.status = 'ACTIVE')
   AND (c.status, c.hidden, c.primary_style_id, c.title, c.creator_id)
       IS DISTINCT FROM (s.status, s.hidden, s.primary_style_id, s.title, s.creator_id)
UNION ALL
SELECT '읽기 모델에는 살아 있는데 원본에서 지워진 작품', count(*)
  FROM evaluation.candidate_artworks c
 WHERE NOT c.deleted AND NOT EXISTS (SELECT 1 FROM artwork.artworks a WHERE a.id = c.artwork_id)
UNION ALL
SELECT '회원 읽기 모델이 app 사용자 읽기 모델과 다름(이름·상태·지갑·멘토)', count(*)
  FROM public.user_profiles u
  LEFT JOIN evaluation.member_profiles m ON m.user_id = u.user_id
 WHERE (m.nickname, m.status, m.wallet_address, m.is_mentor)
       IS DISTINCT FROM (u.nickname, u.status, u.wallet_address, u.is_mentor)
UNION ALL
SELECT '아직 보내지 못한 작품 이벤트(PENDING)', count(*) FROM artwork.artwork_outbox WHERE status = 'PENDING'
UNION ALL
SELECT '멈춘 작품 이벤트(FAILED)', count(*) FROM artwork.artwork_outbox WHERE status = 'FAILED';
