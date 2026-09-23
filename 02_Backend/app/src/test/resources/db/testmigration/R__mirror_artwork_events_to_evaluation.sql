-- 테스트 전용. 운영 DB 에는 적용되지 않는다(src/test/resources).
--
-- 운영에서는 작품 이벤트(artwork.artwork_outbox)를 relay 가 몇 초 간격으로 Evaluation 후보 읽기 모델(V43)에 넣는다.
-- 많은 테스트가 작품을 SQL 로 넣고 곧바로 투표 후보·랭킹·게임을 조회하므로, 테스트 DB 에서는 outbox 에 이벤트가
-- 쓰이는 순간(커밋 시점) 바로 반영해 "이미 전달된 상태"를 흉내 낸다. relay 가 나중에 같은 이벤트를 넣어도 버전이
-- 같아 바뀌지 않는다. 전달 경로 자체는 ArtworkEventRelayTests 가 이 트리거와 무관하게 본다.
CREATE OR REPLACE FUNCTION test_mirror_artwork_event() RETURNS trigger AS $$
DECLARE
    p jsonb := NEW.payload::jsonb;
BEGIN
    INSERT INTO evaluation.candidate_artworks (
        artwork_id, creator_id, status, hidden, deleted, origin, title, primary_style_id, hashtags, hashtag_codes,
        public_prompt, image_object_key, thumb_object_key, medium_object_key, width, height, created_at, version)
    VALUES (
        (p ->> 'artworkId')::bigint, (p ->> 'creatorId')::bigint, p ->> 'status', (p ->> 'hidden')::boolean,
        COALESCE((p ->> 'deleted')::boolean, false), p ->> 'origin', p ->> 'title', (p ->> 'primaryStyleId')::bigint,
        ARRAY(SELECT jsonb_array_elements_text(COALESCE(p -> 'hashtags', '[]'::jsonb))),
        ARRAY(SELECT jsonb_array_elements_text(COALESCE(p -> 'hashtagCodes', '[]'::jsonb))),
        p ->> 'publicPrompt', p ->> 'imageObjectKey', p ->> 'thumbObjectKey', p ->> 'mediumObjectKey',
        (p ->> 'width')::integer, (p ->> 'height')::integer, (p ->> 'createdAt')::timestamptz, (p ->> 'version')::bigint)
    ON CONFLICT (artwork_id) DO UPDATE SET
        creator_id = EXCLUDED.creator_id, status = EXCLUDED.status, hidden = EXCLUDED.hidden, deleted = EXCLUDED.deleted,
        origin = EXCLUDED.origin, title = EXCLUDED.title, primary_style_id = EXCLUDED.primary_style_id,
        hashtags = EXCLUDED.hashtags, hashtag_codes = EXCLUDED.hashtag_codes, public_prompt = EXCLUDED.public_prompt,
        image_object_key = EXCLUDED.image_object_key, thumb_object_key = EXCLUDED.thumb_object_key,
        medium_object_key = EXCLUDED.medium_object_key, width = EXCLUDED.width, height = EXCLUDED.height,
        created_at = EXCLUDED.created_at, version = EXCLUDED.version, updated_at = CURRENT_TIMESTAMP
    WHERE evaluation.candidate_artworks.version < EXCLUDED.version;
    RETURN NULL;
END
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS test_mirror_artwork_event ON artwork.artwork_outbox;
CREATE TRIGGER test_mirror_artwork_event
    AFTER INSERT ON artwork.artwork_outbox
    FOR EACH ROW EXECUTE FUNCTION test_mirror_artwork_event();
