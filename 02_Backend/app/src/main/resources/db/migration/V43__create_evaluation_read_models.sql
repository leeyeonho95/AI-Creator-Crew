-- Evaluation 읽기 모델(MSA 4단계, 상위 설계 §4.3 "후보 작품과 creator 의 로컬 read model", §9 단계 4).
--
-- 투표 후보·게임 후보·작품 요약·랭킹이 artwork 표와 사용자 읽기 모델을 JOIN 하던 것을 evaluation schema 안의 두
-- 읽기 모델로 바꾼다. 채우는 길은 이벤트다:
--   candidate_artworks ← artwork.* 이벤트(artwork_outbox → relay, V37·V40)
--   member_profiles    ← identity.user-created·profile-changed(identity relay 수신처 evaluation, V39)
-- 같은 DB 를 쓰는 전환기라 처음 한 번은 여기서 복사한다(V33·V38 과 같은 방식).

-- ① 작품 스냅샷에 해시태그 code 를 더한다. Rating 순 목록의 해시태그 거르기가 code 로 한다(이름과 다를 수 있다)
CREATE OR REPLACE FUNCTION artwork.artwork_event_snapshot(p_artwork_id bigint) RETURNS jsonb
    LANGUAGE sql STABLE SET search_path = artwork, pg_catalog AS $$
SELECT jsonb_build_object(
           'artworkId', a.id::text,
           'creatorId', a.creator_id::text,
           'status', a.status,
           'hidden', a.hidden,
           'origin', a.origin,
           'title', a.title,
           'primaryStyleId', (SELECT t.tag_id::text FROM artwork_tags t
                               WHERE t.artwork_id = a.id AND t.primary_style ORDER BY t.tag_id LIMIT 1),
           'hashtags', COALESCE((SELECT jsonb_agg(DISTINCT tag.display_name ORDER BY tag.display_name)
                                   FROM artwork_tags t
                                   JOIN tags tag ON tag.id = t.tag_id AND tag.category = 'HASHTAG'
                                  WHERE t.artwork_id = a.id AND NOT t.primary_style), '[]'::jsonb),
           'hashtagCodes', COALESCE((SELECT jsonb_agg(DISTINCT tag.code ORDER BY tag.code)
                                       FROM artwork_tags t
                                       JOIN tags tag ON tag.id = t.tag_id AND tag.category = 'HASHTAG'
                                      WHERE t.artwork_id = a.id AND NOT t.primary_style), '[]'::jsonb),
           'publicPrompt', (SELECT g.prompt FROM artwork_generation_metadata g
                             WHERE g.artwork_id = a.id AND g.prompt_visibility = 'PUBLIC'),
           'imageObjectKey', a.image_object_key,
           'thumbObjectKey', a.image_thumb_object_key,
           'mediumObjectKey', a.image_medium_object_key,
           'width', a.image_width,
           'height', a.image_height,
           'createdAt', to_char(a.created_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"'))
  FROM artworks a
 WHERE a.id = p_artwork_id
$$;

-- 마지막으로 본 스냅샷도 새 모양으로 맞춘다(버전은 그대로). 이 뒤 첫 변경부터 새 모양이 나간다
UPDATE artwork.artwork_event_state s
   SET snapshot = COALESCE(artwork.artwork_event_snapshot(s.artwork_id), 'null'::jsonb)
 WHERE s.snapshot <> 'null'::jsonb;

-- ② 후보 작품. 작품 이벤트 payload 그대로다. 공개 여부는 status = 'ACTIVE' AND NOT hidden AND NOT deleted 로 본다
CREATE TABLE evaluation.candidate_artworks (
    artwork_id        bigint        PRIMARY KEY,
    creator_id        bigint        NOT NULL,
    status            varchar(30)   NOT NULL,
    hidden            boolean       NOT NULL,
    deleted           boolean       NOT NULL DEFAULT false,
    origin            varchar(20),
    title             varchar(150),
    primary_style_id  bigint,
    hashtags          text[]        NOT NULL DEFAULT '{}',
    hashtag_codes     text[]        NOT NULL DEFAULT '{}',
    public_prompt     text,
    image_object_key  varchar(1024),
    thumb_object_key  varchar(1024),
    medium_object_key varchar(1024),
    width             integer,
    height            integer,
    created_at        timestamptz,
    -- artwork.artwork_event_state.version. 이보다 낮은 이벤트는 버린다
    version           bigint        NOT NULL,
    updated_at        timestamptz   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_candidate_artworks_public_style
    ON evaluation.candidate_artworks (primary_style_id, artwork_id)
    WHERE status = 'ACTIVE' AND NOT hidden AND NOT deleted;
CREATE INDEX idx_candidate_artworks_creator ON evaluation.candidate_artworks (creator_id);

CREATE TABLE evaluation.artwork_event_inbox (
    event_id    varchar(160) PRIMARY KEY,
    event_type  varchar(80)  NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO evaluation.candidate_artworks (
    artwork_id, creator_id, status, hidden, origin, title, primary_style_id, hashtags, hashtag_codes, public_prompt,
    image_object_key, thumb_object_key, medium_object_key, width, height, created_at, version)
SELECT s.artwork_id,
       (s.snapshot ->> 'creatorId')::bigint,
       s.snapshot ->> 'status',
       (s.snapshot ->> 'hidden')::boolean,
       s.snapshot ->> 'origin',
       s.snapshot ->> 'title',
       (s.snapshot ->> 'primaryStyleId')::bigint,
       ARRAY(SELECT jsonb_array_elements_text(s.snapshot -> 'hashtags')),
       ARRAY(SELECT jsonb_array_elements_text(s.snapshot -> 'hashtagCodes')),
       s.snapshot ->> 'publicPrompt',
       s.snapshot ->> 'imageObjectKey',
       s.snapshot ->> 'thumbObjectKey',
       s.snapshot ->> 'mediumObjectKey',
       (s.snapshot ->> 'width')::integer,
       (s.snapshot ->> 'height')::integer,
       (s.snapshot ->> 'createdAt')::timestamptz,
       s.version
  FROM artwork.artwork_event_state s
 WHERE s.snapshot <> 'null'::jsonb;

-- ③ 회원 공개 프로필. 창작자 표시(이름·사진·멘토)와 보상 지급 판단(상태·지갑)에 쓴다
CREATE TABLE evaluation.member_profiles (
    user_id        bigint       PRIMARY KEY,
    nickname       varchar(50)  NOT NULL,
    profile_image  varchar(1024),
    status         varchar(20)  NOT NULL,
    is_mentor      boolean      NOT NULL DEFAULT false,
    wallet_address varchar(42),
    -- Identity 의 profile_version. 이보다 낮은 이벤트는 버린다
    version        bigint       NOT NULL,
    updated_at     timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_member_profiles_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'WITHDRAWN'))
);

CREATE TABLE evaluation.member_event_inbox (
    event_id    varchar(160) PRIMARY KEY,
    event_type  varchar(80)  NOT NULL,
    received_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO evaluation.member_profiles (user_id, nickname, profile_image, status, is_mentor, wallet_address, version)
SELECT user_id, nickname, profile_image, status, is_mentor, wallet_address, version
  FROM user_profiles;
