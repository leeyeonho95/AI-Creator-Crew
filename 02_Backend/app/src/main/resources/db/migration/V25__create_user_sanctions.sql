-- 관리자 제재(SC-31).
--
-- `users.status` 를 늘리지 않는 이유. 그 칸은 계정 생명주기다(ACTIVE·SUSPENDED·WITHDRAWN).
-- 화면이 요구하는 REVIEW·REWARD_BLOCKED 를 거기 섞으면 「탈퇴했는데 보상 차감 중」 같은
-- 상태를 표현할 수 없고, 어뷰징 판정과 탈퇴가 한 칸을 다투게 된다.
--
-- 한 사람에 제재는 하나다. 단계를 올리고 내리는 것은 이 행을 갱신하는 것이지 쌓는 것이
-- 아니다 - 쌓으면 화면이 어느 것을 현재 상태로 볼지 매번 정해야 한다(V19 와 같은 판단).
--
-- **제재를 푼 기록도 남긴다.** NORMAL 을 허용하는 이유다. 행을 지우면 「검토했고 문제가
-- 없었다」는 판단이 사라져서, 다음 사람이 같은 유저를 처음부터 다시 판단한다. 행이 없는
-- 것과 NORMAL 행은 같은 뜻이고 조회가 COALESCE 로 합친다.
--
-- **지난 집계는 건드리지 않는다.** 제재는 앞으로를 막는 것이다. 그래서 이 표는 votes 나
-- artwork_ratings 와 아무 관계가 없다 - 컨트랙트에 집계를 고치는 함수가 없는 것과 같은 이유다.

CREATE TABLE user_sanctions (
    user_id    bigint       PRIMARY KEY,
    status     varchar(20)  NOT NULL,
    -- 판정 근거. 라벨만으로는 다음 사람이 판단을 이어받을 수 없다.
    note       varchar(500) NOT NULL DEFAULT '',
    -- 판정한 관리자. 사람이 한 판단이므로 누가 했는지가 기록의 일부다(V19 와 같다).
    decided_by bigint       NOT NULL,
    decided_at timestamptz  NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_user_sanctions_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_user_sanctions_admin
        FOREIGN KEY (decided_by) REFERENCES users (id) ON DELETE RESTRICT,
    -- 프론트 AdminUserStatusSchema 와 같은 목록이다.
    CONSTRAINT ck_user_sanctions_status CHECK (
        status IN ('NORMAL', 'REVIEW', 'REWARD_BLOCKED', 'SUSPENDED')
    )
);

-- 유저 목록의 상태 필터가 이 컬럼으로 고른다.
CREATE INDEX idx_user_sanctions_status ON user_sanctions (status);
