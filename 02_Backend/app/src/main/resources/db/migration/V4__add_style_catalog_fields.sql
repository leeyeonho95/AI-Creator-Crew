ALTER TABLE tags
    DROP CONSTRAINT ck_tags_code_normalized;

ALTER TABLE tags
    ADD COLUMN sort_order integer,
    ADD CONSTRAINT ck_tags_code_format CHECK (
        code <> ''
        AND code = lower(code)
        AND code !~ '[[:space:]#,.]'
    ),
    ADD CONSTRAINT ck_tags_style_sort_order CHECK (
        (category = 'STYLE' AND sort_order IS NOT NULL AND sort_order >= 0)
        OR (category = 'HASHTAG' AND sort_order IS NULL)
    );

CREATE UNIQUE INDEX uk_tags_style_sort_order
    ON tags (sort_order)
    WHERE category = 'STYLE';

INSERT INTO tags (category, code, display_name, sort_order)
VALUES
    ('STYLE', 'style-1', '사실적', 0),
    ('STYLE', 'style-2', '일러스트', 1),
    ('STYLE', 'style-3', '애니메이션풍', 2),
    ('STYLE', 'style-4', '3D 렌더', 3),
    ('STYLE', 'style-5', '수채·회화', 4),
    ('STYLE', 'style-6', '미니멀·그래픽', 5),
    ('STYLE', 'style-7', '사이버·SF', 6),
    ('STYLE', 'style-8', '빈티지·레트로', 7);
