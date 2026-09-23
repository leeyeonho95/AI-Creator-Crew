package com.ssafy.aicc.identity.adapter;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.List;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.identity.service.MyWalletQuery;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient;
import com.ssafy.aicc.blockchain.remote.BlockchainRemoteClient.RequestSnapshot;

/**
 * 토큰 내역을 여덟 출처에서 모은다. 원격 Blockchain 모드에서는 Blockchain 소유 표를
 * SQL로 읽지 않고 가입 보상 상태와 표시 페이지의 보상 거래 해시를 내부 API에서 가져온다.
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
 *   <li><b>MENTORING_PAY</b> — 멘토링 예치. 요청자 쪽이고 {@code mentoring_threads.price} 만큼 음수다
 *   <li><b>MENTORING_EARN</b> — 멘토링 수입. 답변이 끝난 건을 센다. 지급 해시가 아직 없으면
 *       {@code txHash} 는 null 이다(msa-assumed-decisions #4)
 *   <li><b>PROMPT_BUY</b>·<b>PROMPT_SELL</b> — 프롬프트 열람권. {@code prompt_unlocks}(V27) 의
 *       가격만큼 산 사람은 음수, 판 사람은 양수다
 * </ul>
 *
 * <p><b>멘토링 두 줄은 나중에 붙였다.</b> 전에는 「기능 자체가 없어 행이 생기지 않는다」고
 * 적혀 있었는데 멘토링이 구현되면서 틀린 말이 됐다. 30 T 를 실제로 보내고 답변까지 받은
 * 사람의 내역에 그 줄이 없었다(2026-09-23 피드백) — 잔액은 131 에서 101 로 줄었는데
 * 목록은 그대로였다. {@code PROMPT_BUY}·{@code PROMPT_SELL} 도 같은 날 붙었다 — 구매가 서버를
 * 거치지 않아 기록할 표가 없었는데, {@code prompt_unlocks}(V27)와 구매 보고 경로를
 * 만들면서 생겼다.
 *
 * <h2>반환된 예치</h2>
 *
 * <p><b>{@code DECLINED}·{@code EXPIRED} 는 아예 안 싣는다.</b> 거절되거나 72시간이 지나면
 * 토큰이 돌아오므로, 「쓴 것 −30」만 남기면 목록 합계가 잔액과 어긋난다. 반환 줄을 따로
 * 넣는 방법도 있지만 사유를 하나 더 만들어야 하고 화면 enum 도 같이 늘어난다 —
 * <b>잔액과 맞는 것이 먼저다.</b> 「예치했다 돌려받은 기록」이 필요해지면 그때 넣는다.
 *
 * <h2>거래 해시</h2>
 *
 * <p><b>네 출처 모두 해시를 가져온다.</b> 전에는 가입 보상만 조인하고 나머지 셋에는
 * {@code NULL} 을 박아 두어서, 화면이 <b>지급에 성공한 것까지 전부</b> 「체인 기록 없음」
 * 으로 그렸다(2026-09-23 피드백). 해시는 진작 있었고 안 가져왔을 뿐이다.
 *
 * <ul>
 *   <li>투표·게임 — 로컬 모드는 {@code blockchain_requests}, 원격 모드는 Blockchain
 *       Service의 확인된 보상 해시 배치 조회를 청구 번호로 찾는다. 보상 요청이
 *       {@code reference_id} 에 {@code reward_claim_id} 를 문자열로 넣어 둔다
 *       ({@code SessionRewardPayload}·{@code DefaultGameRewardService})
 *   <li>생성 — 소각은 사용자가 직접 부르므로 {@code settle_tx_hash} 컬럼에 있다(V21)
 *   <li>멘토링 — 예치는 {@code escrow_tx_hash}, 지급은 {@code settle_tx_hash} 다(V22).
 *       둘 다 컬럼에 있어 조인이 필요 없다
 * </ul>
 *
 * <p>아직 안 실렸으면 {@code null} 이고, 그때는 화면이 「체인 기록 없음」이라고
 * 적는 것이 <b>맞다</b> — 이제 그 말이 사실이다.
 */
@Component
class JdbcMyWalletQuery implements MyWalletQuery {

	/** `AccruedRewardPayload.SIGNUP_REWARD_AMOUNT`. 숫자가 갈리면 화면과 체인이 다른 말을 한다. */
	private static final int SIGNUP_REWARD = 40;

	/** `RewardOutcome.confirmed` 가 쓰는 쌍당 지급량. `CrewToken.PAIR_REWARD_RATE = 2e18`. */
	private static final int PAIR_REWARD = 2;

	/**
	 * 여덟 출처를 UNION 으로 한 줄씩 편다. <b>갈래마다 열이 여섯 개</b>여야 한다 — 하나라도
	 * {@code request_id} 를 빠뜨리면 조회 전체가 500 이 된다.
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
	private static final String LOCAL_SIGNUP = """
			SELECT 'signup-' || request.id AS entry_id, 'SIGNUP' AS reason,
			       CAST(:signupReward AS bigint) AS amount,
			       COALESCE(request.completed_at, request.created_at) AS at,
			       (SELECT attempt.tx_hash FROM blockchain_transaction_attempts attempt
			         WHERE attempt.id = request.final_attempt_id) AS tx_hash,
			       request.request_id AS request_id
			  FROM blockchain_requests request
			 WHERE request.request_type = 'ACCRUED_REWARD' AND request.status = 'CONFIRMED'
			   AND CAST(:walletAddress AS varchar) IS NOT NULL
			   AND lower(request.reference_id) = lower(CAST(:walletAddress AS varchar))
			""";
	private static final String REMOTE_SIGNUP = """
			SELECT 'signup-' || CAST(:walletAddress AS varchar) AS entry_id, 'SIGNUP' AS reason,
			       CAST(:signupReward AS bigint) AS amount, CAST(:signupAt AS timestamptz) AS at,
			       CAST(:signupTxHash AS varchar) AS tx_hash,
			       CAST(:signupRequestId AS varchar) AS request_id
			 WHERE CAST(:signupAt AS timestamptz) IS NOT NULL
			""";
	private static final String LOCAL_VOTE_HASH = """
			(SELECT attempt.tx_hash FROM blockchain_requests req
			 JOIN blockchain_transaction_attempts attempt ON attempt.id = req.final_attempt_id
			 WHERE req.request_type = 'SESSION_REWARD'
			   AND req.reference_type = 'REWARD_CLAIM'
			   AND req.reference_id = CAST(session.reward_claim_id AS varchar))
			""";
	private static final String LOCAL_GAME_HASH = """
			(SELECT attempt.tx_hash FROM blockchain_requests req
			 JOIN blockchain_transaction_attempts attempt ON attempt.id = req.final_attempt_id
			 WHERE req.request_type = 'GAME_REWARD'
			   AND req.reference_type = 'REWARD_CLAIM'
			   AND req.reference_id = CAST(game.reward_claim_id AS varchar))
			""";

	private static final String ENTRIES_TEMPLATE = """
			WITH ledger AS (
			    %s

			    UNION ALL

			    SELECT 'vote-' || session.id,
			           'VOTE_SESSION',
			           CAST(session.completed_pairs AS bigint) * :pairReward,
			           COALESCE(session.finished_at, session.created_at),
			           %s,
			           'reward:session:' || session.reward_claim_id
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
			           %s,
			           'reward:game:' || game.reward_claim_id
			      FROM game_sessions game
			     WHERE game.user_id = :userId
			       AND game.reward_claim_id IS NOT NULL
			       AND game.earned_tokens > 0


			    UNION ALL

			    -- **프롬프트 구매 — 내가 낸 것.** 구매는 체인으로 직행하므로 우리 표에
			    -- 남은 것이 유일한 기록이다(`prompt_unlocks`, V27)
			    SELECT 'prompt-buy-' || u.id,
			           'PROMPT_BUY',
			           -CAST(u.price AS bigint),
			           u.created_at,
			           u.tx_hash,
			           CAST(NULL AS varchar)
			      FROM prompt_unlocks u
			     WHERE u.buyer_id = :userId

			    UNION ALL

			    -- **프롬프트 판매 — 내가 받은 것.** 전액이 창작자에게 바로 간다(수수료 없음)
			    SELECT 'prompt-sell-' || u.id,
			           'PROMPT_SELL',
			           CAST(u.price AS bigint),
			           u.created_at,
			           u.tx_hash,
			           CAST(NULL AS varchar)
			      FROM prompt_unlocks u
			     WHERE u.seller_id = :userId

			    UNION ALL

			    SELECT 'studio-' || job.id,
			           'STUDIO_GENERATE',
			           -CAST(job.hold_amount AS bigint),
			           COALESCE(job.completed_at, job.created_at),
			           -- 소각은 사용자가 직접 부르고 해시를 settle 로 보고한다(V21)
			           job.settle_tx_hash,
			           CAST(NULL AS varchar)
			      FROM studio_generate_jobs job
			     WHERE job.user_id = :userId
			       AND job.status = 'SUCCEEDED'

			    UNION ALL

			    -- 멘토링 예치(요청자). 돌려받은 건은 빼므로 여기 남은 것은 실제로 나간 돈이다.
			    -- asked_at 은 NOT NULL 이다(V22).
			    SELECT 'mentoring-pay-' || thread.id,
			           'MENTORING_PAY',
			           -CAST(thread.price AS bigint),
			           thread.asked_at,
			           thread.escrow_tx_hash,
			           CAST(NULL AS varchar)
			      FROM mentoring_threads thread
			     WHERE thread.asker_id = :userId
			       AND thread.status NOT IN ('DECLINED', 'EXPIRED')

			    UNION ALL

			    -- 멘토링 수입(멘토). **답변이 끝난 것만 센다** - 컨트랙트가 release() 로
			    -- 실제로 넘길 때 확정되기 때문이다. 예치만 걸린 건을 수입으로 적으면
			    -- 거절·만료됐을 때 받지도 않은 토큰이 내역에 남는다. 지급 해시는 아직 없으면
			    -- null 이고 화면이 「체인 기록 없음」으로 적는다(dev 규칙, msa-assumed-decisions #4).
			    --
			    -- answered_at 에 COALESCE 를 건다. 상태와 시각을 함께 강제하는 제약이 없어서
			    -- ANSWERED 인데 시각이 비어 있으면 정렬 키가 null 이 되고, 읽는 쪽이
			    -- toInstant() 에서 터진다.
			    SELECT 'mentoring-earn-' || thread.id,
			           'MENTORING_EARN',
			           CAST(thread.price AS bigint),
			           COALESCE(thread.answered_at, thread.asked_at),
			           thread.settle_tx_hash,
			           CAST(NULL AS varchar)
			      FROM mentoring_threads thread
			     WHERE thread.mentor_id = :userId
			       AND thread.status = 'ANSWERED'
			)
			""";
	private static final String LOCAL_ENTRIES = ENTRIES_TEMPLATE.formatted(
			LOCAL_SIGNUP, LOCAL_VOTE_HASH, LOCAL_GAME_HASH);
	private static final String REMOTE_ENTRIES = ENTRIES_TEMPLATE.formatted(
			REMOTE_SIGNUP, "CAST(NULL AS varchar)", "CAST(NULL AS varchar)");

	private final JdbcClient jdbcClient;
	private final BlockchainRemoteClient blockchain;
	private final String entries;

	JdbcMyWalletQuery(JdbcClient jdbcClient, ObjectProvider<BlockchainRemoteClient> blockchainProvider) {
		this.jdbcClient = jdbcClient;
		this.blockchain = blockchainProvider.getIfAvailable();
		this.entries = blockchain == null ? LOCAL_ENTRIES : REMOTE_ENTRIES;
	}

	@Override
	public List<Entry> page(long userId, String walletAddress, String reason, int page, int size) {
		Optional<RequestSnapshot> signup = signup(walletAddress);
		String sql = entries + """
				SELECT entry_id, reason, amount, at, tx_hash, request_id
				  FROM ledger
				 WHERE (CAST(:reason AS varchar) IS NULL OR reason = CAST(:reason AS varchar))
				 ORDER BY at DESC, entry_id DESC
				 LIMIT :size OFFSET :offset
				""";
		List<LedgerRow> rows = bind(jdbcClient.sql(sql), userId, walletAddress, reason, signup)
				.param("size", size)
				.param("offset", (long) (page - 1) * size)
				.query((rs, rowNumber) -> new LedgerRow(
						new Entry(rs.getString("entry_id"), rs.getString("reason"),
							rs.getLong("amount"), rs.getObject("at", OffsetDateTime.class).toInstant(),
							rs.getString("tx_hash")), rs.getString("request_id")))
				.list();
		if (blockchain == null) return rows.stream().map(LedgerRow::entry).toList();
		List<String> requestIds = rows.stream().map(LedgerRow::requestId)
				.filter(id -> id != null && (id.startsWith("reward:session:")
						|| id.startsWith("reward:game:"))).distinct().toList();
		Map<String, String> hashes = blockchain.confirmedRewardHashes(requestIds);
		return rows.stream().map(row -> {
			Entry entry = row.entry();
			String hash = row.requestId() == null ? entry.txHash()
					: hashes.getOrDefault(row.requestId(), entry.txHash());
			return new Entry(entry.id(), entry.reason(), entry.amount(), entry.at(), hash);
		}).toList();
	}

	/**
	 * 합계는 <b>필터와 무관하게</b> 전체로 낸다. 화면 위쪽의 「받은 것 / 쓴 것」은 요약이라
	 * 필터를 따라 움직이면 「생성만 골랐더니 받은 토큰이 0 이 됐다」가 된다.
	 * 반면 {@code total} 은 페이지 수를 정하므로 필터를 적용해야 한다.
	 */
	@Override
	public Totals totals(long userId, String walletAddress, String reason) {
		String sql = entries + """
				SELECT COALESCE(SUM(amount) FILTER (WHERE amount > 0), 0)  AS earned,
				       COALESCE(-SUM(amount) FILTER (WHERE amount < 0), 0) AS spent,
				       COUNT(*) FILTER (WHERE CAST(:reason AS varchar) IS NULL
				                        OR reason = CAST(:reason AS varchar)) AS total
				  FROM ledger
				""";
		return bind(jdbcClient.sql(sql), userId, walletAddress, reason, signup(walletAddress))
				.query((rs, rowNumber) -> new Totals(
						rs.getLong("earned"), rs.getLong("spent"), rs.getLong("total")))
				.single();
	}

	private JdbcClient.StatementSpec bind(
			JdbcClient.StatementSpec spec, long userId, String walletAddress, String reason,
			Optional<RequestSnapshot> signup) {
		JdbcClient.StatementSpec bound = spec
				.param("userId", userId)
				.param("walletAddress", walletAddress)
				.param("reason", reason)
				.param("signupReward", SIGNUP_REWARD)
				.param("pairReward", PAIR_REWARD);
		if (blockchain == null) return bound;
		return bound.param("signupAt", signup.map(RequestSnapshot::completedAt).orElse(null))
				.param("signupTxHash", signup.map(RequestSnapshot::txHash).orElse(null))
				.param("signupRequestId", signup.map(RequestSnapshot::requestId).orElse(null));
	}

	private Optional<RequestSnapshot> signup(String walletAddress) {
		if (blockchain == null || walletAddress == null) return Optional.empty();
		Optional<RequestSnapshot> result = blockchain.request(
				"reward:accrued:" + walletAddress.toLowerCase(java.util.Locale.ROOT));
		if (result.isEmpty() || !"CONFIRMED".equals(result.get().status())) return Optional.empty();
		RequestSnapshot snapshot = result.get();
		if (!"ACCRUED_REWARD".equals(snapshot.type())
				|| !walletAddress.equalsIgnoreCase(snapshot.referenceId())
				|| snapshot.completedAt() == null || snapshot.txHash() == null) {
			throw new IllegalStateException("Blockchain Service returned an invalid signup reward");
		}
		return result;
	}

	private record LedgerRow(Entry entry, String requestId) {
	}
}
