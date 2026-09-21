-- FastAPI vocabulary의 픽셀 아트 정식 code는 pixel-art가 아니라 style-9다.
-- 이미 공유된 V10은 수정하지 않고 forward migration으로 현재 계약에 수렴시킨다.
DO $$
DECLARE
    legacy_id bigint;
    canonical_id bigint;
    next_sort_order integer;
BEGIN
    SELECT id INTO legacy_id
    FROM tags
    WHERE category = 'STYLE' AND code = 'pixel-art';

    SELECT id INTO canonical_id
    FROM tags
    WHERE category = 'STYLE' AND code = 'style-9';

    IF canonical_id IS NULL AND legacy_id IS NOT NULL THEN
        UPDATE tags
        SET code = 'style-9',
            display_name = '픽셀 아트',
            taxonomy_version = '0.2',
            active = true,
            updated_at = CURRENT_TIMESTAMP,
            version = version + 1
        WHERE id = legacy_id;
    ELSIF canonical_id IS NULL THEN
        INSERT INTO tags (category, code, display_name, sort_order, taxonomy_version)
        VALUES ('STYLE', 'style-9', '픽셀 아트', 6, '0.2');
    ELSE
        IF legacy_id IS NOT NULL THEN
            SELECT COALESCE(MAX(sort_order), -1) + 1 INTO next_sort_order
            FROM tags
            WHERE category = 'STYLE';

            UPDATE tags
            SET active = false,
                sort_order = next_sort_order,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = legacy_id;
        END IF;

        UPDATE tags
        SET display_name = '픽셀 아트',
            sort_order = 6,
            taxonomy_version = '0.2',
            active = true,
            updated_at = CURRENT_TIMESTAMP,
            version = version + 1
        WHERE id = canonical_id;
    END IF;

    UPDATE tags
    SET display_name = CASE code
            WHEN 'style-3' THEN '애니메이션풍'
            WHEN 'style-5' THEN '수채·회화'
            WHEN 'style-6' THEN '미니멀·그래픽'
            ELSE display_name
        END,
        taxonomy_version = '0.2',
        updated_at = CURRENT_TIMESTAMP,
        version = version + 1
    WHERE category = 'STYLE'
      AND code IN ('style-1', 'style-2', 'style-3', 'style-4', 'style-5', 'style-6', 'style-9');
END $$;
