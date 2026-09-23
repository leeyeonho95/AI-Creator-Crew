package com.ssafy.aicc.evaluation.adapter;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.aicc.evaluation.game.GameSessionState;
import com.ssafy.aicc.evaluation.game.GameSessionStore;

/**
 * 판을 Redis 에 둔다. 투표 세션({@code RedisPlaySessionStore})과 같은 자리다.
 *
 * <p><b>정답이 이 안에 들어 있다.</b> 그래서 화면에 나가는 DTO 와 저장 형식을 절대 같은 것으로
 * 쓰지 않는다 — 여기 담긴 {@code answerArtworkId} 가 응답에 실리면 게임이 끝난다.
 *
 * <p>TTL 은 넉넉하게 둔다. 판을 두고 작품을 보러 갔다 오는 것이 이 게임이 노리는 흐름이라
 * (`resumable`) 짧게 잡으면 돌아왔을 때 판이 없다.
 */
@Component
public class RedisGameSessionStore implements GameSessionStore {

	private static final String SESSION_KEY = "game:session:";
	/** 문제별 전체 집계. 판과 달리 사람을 안 가린다 */
	private static final String STATS_KEY = "game:stats:";

	private static final Duration SESSION_TTL = Duration.ofHours(2);
	private static final Duration STATS_TTL = Duration.ofDays(30);

	private static final String FIELD_SEEN = "seen";
	private static final String FIELD_CORRECT = "correct";

	/**
	 * <b>앱 전역 {@code ObjectMapper} 를 주입받지 않는다.</b> 이건 화면에 나가는 JSON 이 아니라
	 * 저장 형식이다. 전역 설정(이름 규칙, 알 수 없는 필드 처리 따위)을 누가 바꾸면 이미 Redis 에
	 * 들어 있는 판을 못 읽게 된다. 여기서 쓰는 모양은 여기서만 정한다.
	 */
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private final StringRedisTemplate redis;

	public RedisGameSessionStore(StringRedisTemplate redis) {
		this.redis = redis;
	}

	@Override
	public void save(GameSessionState state) {
		try {
			redis.opsForValue().set(SESSION_KEY + state.gameId(), MAPPER.writeValueAsString(state), SESSION_TTL);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("게임 세션을 저장하지 못했다: " + state.gameId(), e);
		}
	}

	@Override
	public Optional<GameSessionState> find(String gameId) {
		String raw = redis.opsForValue().get(SESSION_KEY + gameId);
		if (raw == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(MAPPER.readValue(raw, GameSessionState.class));
		} catch (JsonProcessingException e) {
			/* 저장 형식이 바뀐 채 배포되면 옛 판이 여기서 걸린다. 500 을 내지 않고 만료로 본다 —
			   화면은 시작 화면으로 되돌아가고, 사람은 한 판을 잃을 뿐이다 */
			redis.delete(SESSION_KEY + gameId);
			return Optional.empty();
		}
	}

	@Override
	public void remove(String gameId) {
		redis.delete(SESSION_KEY + gameId);
	}

	@Override
	public void recordAnswer(long answerArtworkId, boolean correct) {
		String key = STATS_KEY + answerArtworkId;
		redis.opsForHash().increment(key, FIELD_SEEN, 1L);
		if (correct) {
			redis.opsForHash().increment(key, FIELD_CORRECT, 1L);
		}
		redis.expire(key, STATS_TTL);
	}

	@Override
	public Optional<Double> accuracyOf(long answerArtworkId) {
		List<Object> values = redis.<String, String>opsForHash()
				.multiGet(STATS_KEY + answerArtworkId, List.of(FIELD_SEEN, FIELD_CORRECT))
				.stream()
				.map(Object.class::cast)
				.toList();

		long seen = toLong(values.get(0));
		if (seen <= 0) {
			return Optional.empty();
		}
		return Optional.of((double) toLong(values.get(1)) / seen);
	}

	private static long toLong(Object value) {
		if (value == null) {
			return 0L;
		}
		try {
			return Long.parseLong(value.toString());
		} catch (NumberFormatException e) {
			return 0L;
		}
	}
}
