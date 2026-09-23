-- 스튜디오에서 고를 수 있는 생성 모델. 설계: docs/features/studio-image-generation.md 5절
--
-- 문서는 "다음 번호는 V10" 이라고 적었지만 그 사이 V10 이 스타일 카탈로그 변경에 쓰였다.
-- 그래서 V11 이다.
--
-- ai_analysis_jobs(ERD)와 합치지 않는다. 그 테이블은 artwork_id NOT NULL 인데
-- 생성 시점에는 artwork 가 아직 없다.
--
-- 이 표는 **화면·과금용 필드만** 갖는다. 실제 픽셀 치수·스텝 수·체크포인트 경로는
-- AI 서버 레지스트리(05_ML/generation/registry.py)가 정본이고 밖으로 나가지 않는다.
--
-- ⚠️ 표가 두 곳에 있다. EC2 → GPU 방향이 교육망에서 막혀 있어(실측) Spring 이 AI 서버의
-- GET /models 를 동기 호출할 수 없기 때문이다. 그래서 여기에 사본을 둔다.
-- AI 레지스트리의 name·price_token·sort_order·aspects·resolutions 를 바꾸면
-- 이 표도 같이 고쳐야 한다. 한쪽만 고치면 화면과 생성 결과가 어긋난다.

CREATE TABLE studio_models (
    id           varchar(50)  PRIMARY KEY,
    display_name varchar(100) NOT NULL,
    price_token  integer      NOT NULL,
    sort_order   integer      NOT NULL,
    is_active    boolean      NOT NULL DEFAULT true,
    aspects      text[]       NOT NULL,
    resolutions  integer[]    NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT ck_studio_models_id_not_blank CHECK (btrim(id) <> ''),
    CONSTRAINT ck_studio_models_display_name_not_blank CHECK (btrim(display_name) <> ''),
    -- 정수 T 단위다. 0 은 무료 모델을 열 여지로 남긴다.
    CONSTRAINT ck_studio_models_price_token CHECK (price_token >= 0),
    CONSTRAINT ck_studio_models_sort_order CHECK (sort_order >= 0),
    -- 빈 배열이면 화면에서 아무 조합도 고를 수 없어 생성이 불가능하다.
    -- array_length 를 쓰면 안 된다 — 빈 배열에서 NULL 을 반환하고 NULL >= 1 은 NULL 이라
    -- CHECK 가 통과한다(CHECK 는 FALSE 일 때만 막는다). cardinality 는 0 을 준다.
    CONSTRAINT ck_studio_models_aspects_not_empty CHECK (cardinality(aspects) >= 1),
    CONSTRAINT ck_studio_models_resolutions_not_empty CHECK (cardinality(resolutions) >= 1),
    -- 프론트 계약(schema.ts AspectSchema)이 받는 값만 허용한다. 그 밖의 값은
    -- 화면에서 zod 파싱이 실패해 스튜디오 전체가 뜨지 않는다.
    CONSTRAINT ck_studio_models_aspects_known CHECK (
        aspects <@ ARRAY['1:1', '4:5', '3:2', '16:9', '9:16']::text[]
    ),
    CONSTRAINT ck_studio_models_resolutions_known CHECK (
        resolutions <@ ARRAY[1024, 1536, 2048]::integer[]
    )
);

-- 화면은 활성 모델만 sort_order 순으로 받는다.
CREATE INDEX idx_studio_models_active_sort ON studio_models (is_active, sort_order, id);

-- 시드는 AI 레지스트리(05_ML/generation/registry.py MODELS)의 값을 그대로 옮긴 것이다.
--
-- 2048 은 넣지 않는다. AI 서버가 아직 열지 않았고(sdxl-base 의 resolutions 가 [1024, 1536]),
-- 여기서 빼 두면 프론트 수정 없이 선택지에서 사라진다.
INSERT INTO studio_models (id, display_name, price_token, sort_order, is_active, aspects, resolutions)
VALUES
    ('sdxl-lightning-4', '빠른 생성 (4스텝)', 1, 10, true,
     ARRAY['1:1', '4:5', '3:2', '16:9', '9:16']::text[], ARRAY[1024, 1536]::integer[]),
    ('sdxl-base', 'SDXL 1.0', 3, 20, true,
     ARRAY['1:1', '4:5', '3:2', '16:9', '9:16']::text[], ARRAY[1024, 1536]::integer[]);
