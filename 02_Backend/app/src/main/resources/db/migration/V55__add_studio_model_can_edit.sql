-- 「기준 그림에서 고치기」를 할 수 있는 모델인가.
--
-- ── 왜 DB 인가 ────────────────────────────────────────────────
--
-- AI 가이드가 켜지면 화면이 **고칠 수 있는 모델로 바꾸고 선택을 잠근다.** 그 판단의
-- 근거가 이 칸이다. 없으면 프론트가 모든 모델을 「못 고친다」로 읽어(기본 false),
-- 가이드를 켜도 모델이 안 바뀌고 고쳐가기가 기준 그림을 안 보낸다.
--
-- ⚠️ **schema 를 반드시 적는다.** V44 가 studio 표를 `studio` schema 로 옮겼고, migration 은
--    app 의 검색 경로로 도는 것이 아니라 대상 DB 에 그대로 적용된다. 이름만 쓰면
--    artwork-service 처럼 그 schema 를 안 보는 쪽에서 `relation "studio_models" does not exist` 로 죽는다.
--
-- ⚠️ 모델 목록은 **05_ML 프록시가 아니라 이 표**가 정본이다. `StudioModelQueryService`
--    가 여기서 읽어 그대로 내보낸다. 그래서 05_ML 레지스트리에 모델을 더해도
--    **이 표에 행이 없으면 화면에 안 나온다.** 시드가 registry.py 를 옮겨 적은 것도 그래서다.
ALTER TABLE studio.studio_models
    ADD COLUMN can_edit boolean NOT NULL DEFAULT false;

COMMENT ON COLUMN studio.studio_models.can_edit IS
    '기준 그림을 받아 고칠 수 있는가. 05_ML registry.py 의 backend=gms 와 같은 값이어야 한다';

-- GMS 이미지.
--
-- 긴 문장에서 화풍·동작이 밀리는 것은 SDXL 의 CLIP 인코더 한계라, LLM 인코더를 쓰는
-- 모델을 나란히 올린다. 값은 05_ML `registry.py` 의 `gms-image` 를 그대로 옮겼다 —
-- price_token 30 · sort_order 25 · resolutions [1024].
--
-- ⚠️ **해상도가 1024 하나뿐이다.** 원격이 이미 1024급으로 주므로 키우지 않는다.
--
-- ⚠️ `is_active` 를 true 로 둔다. 실제로 쓸 수 있는지는 05_ML 이 `GMS_KEY` 유무로
--    판단해 `/models` 에서 가리지만, 그 목록은 화면이 보지 않는다. 키가 없으면
--    생성 요청이 실패하므로 **키를 넣을 때까지 운영에서는 비활성으로 두는 편이 낫다** —
--    아래 한 줄로 끄고 켤 수 있다.
--      UPDATE studio.studio_models SET is_active = false WHERE id = 'gms-image';
INSERT INTO studio.studio_models (id, display_name, price_token, sort_order, is_active, aspects, resolutions, can_edit)
VALUES ('gms-image', 'GMS 이미지', 30, 25, true,
        ARRAY['1:1', '4:5', '3:2', '16:9', '9:16']::text[], ARRAY[1024]::integer[], true)
ON CONFLICT (id) DO NOTHING;
