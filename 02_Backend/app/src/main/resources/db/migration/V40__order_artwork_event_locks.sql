-- 작품 이벤트 트리거 개선(MSA 3a 검증 후속).
--
-- ① 잠금 순서. V37 은 바뀐 행마다 지연 트리거가 돌아, 여러 작품을 바꾼 트랜잭션은 커밋 때 artwork_event_state
--    행을 "바꾼 순서"로 잠갔다. 두 트랜잭션이 두 작품을 반대 순서로 바꾸면 V37 전에는 없던 교착이 생긴다.
--    이제 바뀐 순간에는 작품 번호만 트랜잭션 임시 표에 적고(즉시 트리거), 커밋 때 첫 지연 트리거가 적힌 작품을
--    **번호 오름차순으로** 한 번씩 처리한다. 뒤의 지연 트리거는 할 일이 없다. 행마다 스냅샷을 다시 계산하지 않아
--    대량 변경도 가벼워진다(작품당 한 번).
-- ② 태그 트리거. 스냅샷에 들어가는 태그 값은 해시태그 이름뿐이다(대표 화풍은 번호로 싣는다). 해시태그의 이름·분류가
--    바뀔 때만 그 태그를 단 작품을 다시 본다. 어휘 동기화가 분류 태그를 고칠 때마다 수천 작품을 다시 계산하던 것을 없앤다.
DROP TRIGGER trg_artwork_event_artworks ON artwork.artworks;
DROP TRIGGER trg_artwork_event_artwork_tags ON artwork.artwork_tags;
DROP TRIGGER trg_artwork_event_generation_metadata ON artwork.artwork_generation_metadata;
DROP TRIGGER trg_artwork_event_tags ON artwork.tags;
DROP FUNCTION artwork.artwork_event_touch();
DROP FUNCTION artwork.artwork_event_touch_tag();

-- 이번 트랜잭션에서 바뀐 작품. 세션마다 한 번 만들고 커밋 때 비운다(ON COMMIT DELETE ROWS 는 지연 트리거가 끝난 뒤 돈다)
CREATE FUNCTION artwork.artwork_event_remember(p_artwork_id bigint) RETURNS void
    LANGUAGE plpgsql SET search_path = artwork, pg_catalog AS $$
BEGIN
    IF p_artwork_id IS NULL THEN
        RETURN;
    END IF;
    IF to_regclass('pg_temp.artwork_event_touched') IS NULL THEN
        CREATE TEMP TABLE artwork_event_touched (artwork_id bigint PRIMARY KEY) ON COMMIT DELETE ROWS;
    END IF;
    INSERT INTO pg_temp.artwork_event_touched (artwork_id) VALUES (p_artwork_id) ON CONFLICT DO NOTHING;
END
$$;

-- TG_ARGV[0] 은 작품 번호가 든 열 이름이다(artworks.id, 나머지는 artwork_id)
CREATE FUNCTION artwork.artwork_event_mark() RETURNS trigger
    LANGUAGE plpgsql SET search_path = artwork, pg_catalog AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        PERFORM artwork_event_remember((to_jsonb(OLD) ->> TG_ARGV[0])::bigint);
    ELSE
        PERFORM artwork_event_remember((to_jsonb(NEW) ->> TG_ARGV[0])::bigint);
    END IF;
    RETURN NULL;
END
$$;

CREATE FUNCTION artwork.artwork_event_mark_tag() RETURNS trigger
    LANGUAGE plpgsql SET search_path = artwork, pg_catalog AS $$
BEGIN
    PERFORM artwork_event_remember(t.artwork_id) FROM artwork_tags t WHERE t.tag_id = NEW.id;
    RETURN NULL;
END
$$;

-- 커밋 때 적힌 작품을 번호 순으로 처리한다. 두 트랜잭션이 같은 작품들을 건드려도 같은 순서로 잠근다
CREATE FUNCTION artwork.artwork_event_flush() RETURNS trigger
    LANGUAGE plpgsql SET search_path = artwork, pg_catalog AS $$
DECLARE
    v_id bigint;
BEGIN
    IF to_regclass('pg_temp.artwork_event_touched') IS NULL THEN
        RETURN NULL;
    END IF;
    FOR v_id IN SELECT artwork_id FROM pg_temp.artwork_event_touched ORDER BY artwork_id LOOP
        PERFORM artwork_event_sync(v_id);
    END LOOP;
    DELETE FROM pg_temp.artwork_event_touched;
    RETURN NULL;
END
$$;

CREATE TRIGGER trg_artwork_event_mark_artworks
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artworks
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_mark('id');
CREATE TRIGGER trg_artwork_event_mark_artwork_tags
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artwork_tags
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_mark('artwork_id');
CREATE TRIGGER trg_artwork_event_mark_generation_metadata
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artwork_generation_metadata
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_mark('artwork_id');
CREATE TRIGGER trg_artwork_event_mark_tags
    AFTER UPDATE OF display_name, category ON artwork.tags
    FOR EACH ROW
    WHEN ((OLD.category = 'HASHTAG' OR NEW.category = 'HASHTAG')
          AND (OLD.display_name, OLD.category) IS DISTINCT FROM (NEW.display_name, NEW.category))
    EXECUTE FUNCTION artwork.artwork_event_mark_tag();

CREATE CONSTRAINT TRIGGER trg_artwork_event_flush_artworks
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artworks
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_flush();
CREATE CONSTRAINT TRIGGER trg_artwork_event_flush_artwork_tags
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artwork_tags
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_flush();
CREATE CONSTRAINT TRIGGER trg_artwork_event_flush_generation_metadata
    AFTER INSERT OR UPDATE OR DELETE ON artwork.artwork_generation_metadata
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION artwork.artwork_event_flush();
CREATE CONSTRAINT TRIGGER trg_artwork_event_flush_tags
    AFTER UPDATE OF display_name, category ON artwork.tags
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    WHEN ((OLD.category = 'HASHTAG' OR NEW.category = 'HASHTAG')
          AND (OLD.display_name, OLD.category) IS DISTINCT FROM (NEW.display_name, NEW.category))
    EXECUTE FUNCTION artwork.artwork_event_flush();
