-- 작품 이벤트 트리거 순서(3b 검증 후속).
--
-- PostgreSQL 은 같은 시점의 AFTER 트리거를 이름순으로 돌린다. V40 의 이름은 flush 가 mark 보다 앞이라, 지연 트리거가
-- 즉시 모드로 도는 경우(SET CONSTRAINTS ALL IMMEDIATE)에는 flush 가 작품 번호가 적히기 전에 돌아 이벤트가 빠졌다.
-- 지금 코드에는 그 설정을 쓰는 곳이 없지만, 누가 켜도 빠지지 않게 번호로 순서를 고정한다(1 적기 → 2 처리).
--
-- 덧붙여 V40 머리말의 "대량 변경도 가벼워진다"는 해시태그 이름 변경처럼 한 번에 많은 작품을 다시 보는 경우에만
-- 맞다. 작품마다 한 번씩 바뀌는 대량 변경은 임시 표를 거치는 만큼 V37 보다 조금 느리다(작품 3000개 기준 약 1.6~1.8배,
-- 3b 검증). 운영의 단건 흐름에는 영향이 없다.
ALTER TRIGGER trg_artwork_event_mark_artworks ON artwork.artworks
    RENAME TO trg_artwork_event_1_mark_artworks;
ALTER TRIGGER trg_artwork_event_mark_artwork_tags ON artwork.artwork_tags
    RENAME TO trg_artwork_event_1_mark_artwork_tags;
ALTER TRIGGER trg_artwork_event_mark_generation_metadata ON artwork.artwork_generation_metadata
    RENAME TO trg_artwork_event_1_mark_generation_metadata;
ALTER TRIGGER trg_artwork_event_mark_tags ON artwork.tags
    RENAME TO trg_artwork_event_1_mark_tags;
ALTER TRIGGER trg_artwork_event_flush_artworks ON artwork.artworks
    RENAME TO trg_artwork_event_2_flush_artworks;
ALTER TRIGGER trg_artwork_event_flush_artwork_tags ON artwork.artwork_tags
    RENAME TO trg_artwork_event_2_flush_artwork_tags;
ALTER TRIGGER trg_artwork_event_flush_generation_metadata ON artwork.artwork_generation_metadata
    RENAME TO trg_artwork_event_2_flush_generation_metadata;
ALTER TRIGGER trg_artwork_event_flush_tags ON artwork.tags
    RENAME TO trg_artwork_event_2_flush_tags;
