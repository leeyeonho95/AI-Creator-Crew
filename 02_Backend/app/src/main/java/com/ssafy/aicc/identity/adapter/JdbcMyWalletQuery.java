package com.ssafy.aicc.identity.adapter;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.service.MyWalletQuery;

/**
 * 토큰 내역을 네 출처에서 모은다.
 *
 * <p>새 표를 만들지 않는 대신 이미 남아 있는 기록을 합친다. 금액이 전부 상수이거나
 * 컬럼에 있어서 가능하다.
 *
 * <ul>
 *   <li><b>SIGNUP</b> — 가입 보상. {@code blockchain_requests} 의 {@code ACCRUED_REWARD} 이고
 *       {@code reference_id} 가 내 지갑 주소다. 금액 40 은 {@code AccruedRewardPayload} 의 상수
 *   <li><b>VOTE_SESSION</b> — 투표 보상. 보상 청구가 붙은 완료 세션이고
 *       금액은 {@code completed_pairs × 2} 다({@code RewardOutcome.confirmed})
 *   <li><b>GAME</b> — 안목 게임 보상. 청구가 붙은 판이고 금액은 {@code earned_tokens} 다.
 *       난이도별 2·5·9 T 를 오프체인에서 합산한 값이라 <b>여기서 다시 계산하지 않는다</b>
 *   <li><b>STUDIO_GENERATE</b> — 생성 소비. 성공한 잡의 {@code hold_amount} 다
 * </ul>
 *
 * <p>{@code MENTORING_*}·{@code PROMPT_*} 는 기능 자체가 없어 행이 생기지 않는다.
 */
@Component
class JdbcMyWalletQuery implements MyWalletQuery {

	/** `AccruedRewardPayload.SIGNUP_REWARD_AMOUNT`. 숫자가 갈리면 화면과 체인이 다른 말을 한다. */
	private static final int SIGNUP_REWARD = 40;

	/** `RewardOutcome.confirmed` 가 쓰는 쌍당 지급량. `CrewToken.PAIR_REWARD_RATE = 2e18`. */
	private static final int PAIR_REWARD = 2;

	/**
	 * 세 출처를 UNION 으로 한 줄씩 편다.
	 *
	 * <p>{@code id} 는 출처를 접두어로 붙인다. 표가 달라 숫자 id 가 겹치기 때문이다 —
	 * 화면이 이것을 목록 key 로 쓴다.
	 *
	 * <p>가입 보상은 <b>확정된 것만</b> 넣는다. 요청 중이거나 실패한 것을 내역에 적으면
	 * 받지도 않은 토큰이 화면에 뜬다. 투표와 게임 보상은 청구가 붙었는지로 가린다.
	 *
	 * <p><b>세 출처의 기준이 같지 않다.</b> 가입만 체인 확정을 보고 나머지는 청구 발급까지만
	 * 본다. 그래서 투표·게임은 지급이 실패해도 내역에 남는다. 게임을 더하면서 투표와 같은
	 * 기준으로 맞췄다 — 둘이 다르면 「게임만 안 보인다」가 또 생긴다. 확정 기준으로 통일하는
	 * 것은 세 출처를 함께 바꿔야 하는 별개 작업이다.
	 */
	private static final String ENTRIES = """
			WITH ledger AS (
			    SELECT 'signup-' || request.id            AS entry_id,
			           'SIGNUP'                           AS reason,
			           CAST(:signupReward AS bigint)      AS amount,
			           COALESCE(request.completed_at, request.created_at) AS at,
			           (SELECT attempt.tx_hash
			              FROM blockchain_transaction_attempts attempt
			             WHERE attempt.id = request.final_attempt_id)     AS tx_hash
			      FROM blockchain_requests request
			     WHERE request.request_type = 'ACCRUED_REWARD'
			       AND request.status = 'CONFIRMED'
			       -- CAST 가 없으면 Postgres 가 파라미터 타입을 못 정한다.
			       -- 비교 양쪽이 다 파라미터인 자리(IS NOT NULL)라 추론할 근거가 없어
			       -- "could not determine data type of parameter" 로 질의가 통째로 실패한다.
			       AND CAST(:walletAddress AS varchar) IS NOT NULL
			       AND lower(request.reference_id) = lower(CAST(:walletAddress AS varchar))

			    UNION ALL

			    SELECT 'vote-' || session.id,
			           'VOTE_SESSION',
			           CAST(session.completed_pairs AS bigint) * :pairReward,
			           COALESCE(session.finished_at, session.created_at),
			           NULL
			      FROM play_sessions session
			     WHERE session.user_id = :userId
			       AND session.reward_claim_id IS NOT NULL
			       AND session.completed_pairs > 0

			    UNION ALL

			    -- 금액은 컬럼 그대로다. 투표처럼 단가를 곱하면 안 된다 - 난이도별 2·5·9 T 를
			    -- 게임 쪽에서 이미 합산해 넣은 값이다.
			    -- finished_at 은 NOT NULL 이라 COALESCE 가 필요 없다(V18).
			    SELECT 'game-' || game.id,
			           'GAME',
			           CAST(game.earned_tokens AS bigint),
			           game.finished_at,
			           NULL
			      FROM game_sessions game
			     WHERE game.user_id = :userId
			       AND game.reward_claim_id IS NOT NULL
			       AND game.earned_tokens > 0

			    UNION ALL

			    SELECT 'studio-' || job.id,
			           'STUDIO_GENERATE',
			           -CAST(job.hold_amount AS bigint),
			           COALESCE(job.completed_at, job.created_at),
			           NULL
			      FROM studio_generate_jobs job
			     WHERE job.user_id = :userId
			       AND job.status = 'SUCCEEDED'
			)
			""";

	private final JdbcClient jdbcClient;

	JdbcMyWalletQuery(JdbcClient jdbcClient) {
		this.jdbcClient = jdbcClient;
	}

	@Override
	public List<Entry> page(long userId, String walletAddress, String reason, int page, int size) {
		String sql = ENTRIES + """
				SELECT entry_id, reason, amount, at, tx_hash
				  FROM ledger
				 WHERE (CAST(:reason AS varchar) IS NULL OR reason = CAST(:reason AS varchar))
				 ORDER BY at DESC, entry_id DESC
				 LIMIT :size OFFSET :offset
				""";
		return bind(jdbcClient.sql(sql), userId, walletAddress, reason)
				.param("size", size)
				.param("offset", (long) (page - 1) * size)
				.query((rs, rowNumber) -> new Entry(
						rs.getString("entry_id"),
						rs.getString("reason"),
						rs.getLong("amount"),
						rs.getObject("at", OffsetDateTime.class).toInstant(),
						rs.getString("tx_hash")))
				.list();
	}

	/**
	 * 합계는 <b>필터와 무관하게</b> 전체로 낸다. 화면 위쪽의 「받은 것 / 쓴 것」은 요약이라
	 * 필터를 따라 움직이면 「생성만 골랐더니 받은 토큰이 0 이 됐다」가 된다.
	 * 반면 {@code total} 은 페이지 수를 정하므로 필터를 적용해야 한다.
	 */
	@Override
	public Totals totals(long userId, String walletAddress, String reason) {
		String sql = ENTRIES + """
				SELECT COALESCE(SUM(amount) FILTER (WHERE amount > 0), 0)  AS earned,
				       COALESCE(-SUM(amount) FILTER (WHERE amount < 0), 0) AS spent,
				       COUNT(*) FILTER (WHERE CAST(:reason AS varchar) IS NULL
				                        OR reason = CAST(:reason AS varchar)) AS total
				  FROM ledger
				""";
		return bind(jdbcClient.sql(sql), userId, walletAddress, reason)
				.query((rs, rowNumber) -> new Totals(
						rs.getLong("earned"), rs.getLong("spent"), rs.getLong("total")))
				.single();
	}

	private JdbcClient.StatementSpec bind(
			JdbcClient.StatementSpec spec, long userId, String walletAddress, String reason) {
		return spec
				.param("userId", userId)
				.param("walletAddress", walletAddress)
				.param("reason", reason)
				.param("signupReward", SIGNUP_REWARD)
				.param("pairReward", PAIR_REWARD);
	}
}
