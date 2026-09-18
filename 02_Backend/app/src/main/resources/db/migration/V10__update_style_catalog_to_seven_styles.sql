-- 기획에서 확정한 활성 Style 7종으로 카탈로그를 전환한다.
-- 기존 Style ID는 작품·투표·랭킹·온체인 기록의 의미를 보존하기 위해 삭제하거나 재사용하지 않는다.

-- sort_order unique 충돌 없이 순서를 재배치하기 위한 임시 범위다.
UPDATE tags
SET sort_order = sort_order + 100,
    updated_at = CURRENT_TIMESTAMP,
    version = version + 1
WHERE category = 'STYLE';

UPDATE tags
SET display_name = '사실적', sort_order = 0, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-1';

UPDATE tags
SET display_name = '애니', sort_order = 1, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-3';

UPDATE tags
SET display_name = '일러스트', sort_order = 2, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-2';

UPDATE tags
SET display_name = '수채화', sort_order = 3, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-5';

UPDATE tags
SET display_name = '3D 렌더', sort_order = 4, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-4';

UPDATE tags
SET display_name = '그래픽', sort_order = 5, active = true,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-6';

-- 과거 참조 무결성을 위해 행과 기존 의미는 유지하되 신규 선택·평가 범위에서는 제외한다.
UPDATE tags
SET active = false, sort_order = 106,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-7';

UPDATE tags
SET active = false, sort_order = 107,
    updated_at = CURRENT_TIMESTAMP, version = version + 1
WHERE category = 'STYLE' AND code = 'style-8';

INSERT INTO tags (category, code, display_name, sort_order)
VALUES ('STYLE', 'pixel-art', '픽셀아트', 6);
