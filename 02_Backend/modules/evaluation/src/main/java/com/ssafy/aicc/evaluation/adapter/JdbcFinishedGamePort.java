package com.ssafy.aicc.evaluation.adapter;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.evaluation.game.FinishedGamePort;
import com.ssafy.aicc.evaluation.game.GameSessionState;

/**
 * 끝난 판을 {@code game_sessions} 에 남긴다.
 *
 * <p><b>같은 판을 두 번 넣어도 줄이 하나다.</b> {@code game_key} 에 UNIQUE 가 걸려 있어
 * {@code ON CONFLICT DO NOTHING} 으로 흘려보내고, 이미 있던 줄의 {@code reward_claim_id} 를
 * 그대로 돌려준다. 마지막 채점 응답이 네트워크에서 날아가 화면이 다시 보내는 일이 있는데,
 * 그때 키가 새로 나가면 토큰이 두 번 나간다.
 */
@Component
class JdbcFinishedGamePort implements FinishedGamePort {

	private static final String INSERT = """
			INSERT INTO game_sessions (
				game_key, user_id, kind, total_questions, correct_count, earned_tokens,
				reward_claim_id, finished_at
			)
			VALUES (
				:gameKey, :userId, :kind, :total, :correct, :earned,
				nextval('reward_claim_id_seq'), :finishedAt
			)
			ON CONFLICT (game_key) DO NOTHING
			""";

	private static final String SELECT_CLAIM =
			"SELECT reward_claim_id FROM game_sessions WHERE game_key = :gameKey";

	private final JdbcClient jdbcClient;
	private final Clock clock;

	JdbcFinishedGamePort(JdbcClient jdbcClient, Clock clock) {
		this.jdbcClient = jdbcClient;
		this.clock = clock;
	}

	@Override
	@Transactional
	public long record(GameSessionState finished) {
		jdbcClient.sql(INSERT)
				.param("gameKey", finished.gameId())
				.param("userId", finished.userId())
				.param("kind", finished.kind().name())
				.param("total", finished.total())
				.param("correct", finished.correct())
				.param("earned", finished.earned())
				.param("finishedAt", OffsetDateTime.now(clock))
				.update();

		Optional<Long> claimId = jdbcClient.sql(SELECT_CLAIM)
				.param("gameKey", finished.gameId())
				.query(Long.class)
				.optional();

		return claimId.orElseThrow(
				() -> new IllegalStateException("게임 기록이 사라졌다: " + finished.gameId()));
	}
}
