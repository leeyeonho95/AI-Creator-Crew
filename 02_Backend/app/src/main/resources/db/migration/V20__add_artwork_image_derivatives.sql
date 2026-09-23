-- 썸네일·중간본 파생 이미지.
--
-- 왜 필요한가. 지금은 모든 화면이 **원본 objectKey 하나**를 Presigned GET 으로 내보낸다.
-- 업로드 상한이 10MB 이고 갤러리 한 쪽이 20장이라 최악의 경우 한 쪽에서 200MB 를 받는다.
-- 투표는 더 나쁘다 - 한 세션이 20쌍이면 40장이다.
--
-- `loading="lazy"` 는 시작을 미룰 뿐 스크롤하면 다 받는다. 목 이미지가 장당 43KB 라
-- 지금은 안 드러나지만 실제 작품을 넣는 순간 드러난다.
--
-- 값은 **objectKey** 이지 URL 이 아니다. Presigned URL 은 수명이 짧아 저장하면 안 된다.
--
-- nullable 인 이유는 둘이다.
--   1. 이 migration 이전에 올라온 작품에는 파생본이 없다. 읽는 쪽이 원본으로 떨어진다(fallback).
--   2. 파생 생성 실패가 업로드를 막지 않는다. 그림은 이미 저장소에 올라가 있고,
--      썸네일이 없다고 등록을 거부하면 사용자가 잃는 것이 더 크다.

ALTER TABLE artworks
    -- 격자 화면용. 긴 변 512px JPEG. 갤러리·내 작품·랭킹·프로필 최근 작품이 쓴다.
    ADD COLUMN image_thumb_object_key  varchar(1024),
    -- 한 장을 크게 보는 화면용. 긴 변 1024px JPEG. 작품 상세·투표 비교·검수 화면이 쓴다.
    ADD COLUMN image_medium_object_key varchar(1024);

-- 원본과 같은 규칙으로 중복을 막는다. 파생본 키가 겹치면 다른 작품의 그림이 보인다.
CREATE UNIQUE INDEX uk_artworks_image_thumb_object_key
    ON artworks (image_thumb_object_key)
    WHERE image_thumb_object_key IS NOT NULL;

CREATE UNIQUE INDEX uk_artworks_image_medium_object_key
    ON artworks (image_medium_object_key)
    WHERE image_medium_object_key IS NOT NULL;
