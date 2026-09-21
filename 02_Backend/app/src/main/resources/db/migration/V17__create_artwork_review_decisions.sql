-- 관리자 작품 검수 결정(SC-30).
--
-- 왜 표가 필요한가. `artworks.status` 만으로는 REJECTED 가 **왜** 반려됐는지 남지 않는다.
-- 창작자에게 사유가 가야 하고, 이의신청이 들어왔을 때 판단 근거가 있어야 하며,
-- 「이 창작자의 이전 반려 수」(화면의 priorRejections)가 반복 위반을 가려낸다.
--
-- 승인도 함께 적는다. 승인만 status 로 남기면 「검사를 통과해서 ACTIVE」와
-- 「AI 를 끄고 올려서 ACTIVE」를 구별할 수 없다.
--
-- 한 작품에 결정은 하나다. 번복은 이 행을 갱신하는 것이지 쌓는 것이 아니다 -
-- 쌓으면 화면이 어느 것을 최종으로 볼지 매번 정해야 한다.

CREATE TABLE artwork_review_decisions (
    artwork_id  bigint       PRIMARY KEY,
    -- 결정한 관리자. 사람이 한 판단이므로 누가 했는지가 기록의 일부다.
    admin_id    bigint       NOT NULL,
    approved    boolean      NOT NULL,
    -- 반려 사유. 프론트 RejectReasonSchema 와 같은 목록이다.
    reason      varchar(20),
    -- 관리자 메모. 라벨만으로는 판단 근거가 안 된다.
    note        varchar(500) NOT NULL DEFAULT '',
    decided_at  timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_artwork_review_decisions_artwork
        FOREIGN KEY (artwork_id) REFERENCES artworks (id) ON DELETE CASCADE,
    CONSTRAINT fk_artwork_review_decisions_admin
        FOREIGN KEY (admin_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_artwork_review_decisions_reason CHECK (
        reason IS NULL OR reason IN (
            'SEXUAL', 'VIOLENCE', 'HATE', 'COPYRIGHT', 'NOT_AI', 'DUPLICATE', 'OTHER'
        )
    ),
    -- 반려에는 사유가 반드시 있고, 승인에는 없다.
    -- 이유 없는 반려를 허용하면 창작자에게 보낼 말이 없어진다.
    CONSTRAINT ck_artwork_review_decisions_reason_required CHECK (
        (approved = true AND reason IS NULL)
        OR (approved = false AND reason IS NOT NULL)
    )
);

-- 처리함 탭이 최신순으로 읽는다.
CREATE INDEX idx_artwork_review_decisions_decided_at
    ON artwork_review_decisions (decided_at DESC);

-- priorRejections 집계가 창작자별 반려 수를 센다.
CREATE INDEX idx_artwork_review_decisions_rejected
    ON artwork_review_decisions (artwork_id)
    WHERE approved = false;
