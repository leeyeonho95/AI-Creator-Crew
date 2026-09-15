package com.ssafy.aicc.evaluation.session;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.core.SessionCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import com.ssafy.aicc.evaluation.pairing.DrawnPair;
import com.ssafy.aicc.evaluation.pairing.GapBand;

/**
 * {@link PlaySessionStore}의 Redis 구현. 키 접두어는 {@code aicc:play:}.
 *
 * <p>여러 키를 함께 바꾸는 발급·소비·완료는 Lua 스크립트 하나로 묶어 부분 실패를 없앤다.
 * 값은 Lua가 읽어야 하므로 JSON이 아닌 Hash 필드와 평문이다.
 */
@Repository
public class RedisPlaySessionStore implements PlaySessionStore {

	static final String KEY_PREFIX = "aicc:play:";
	static final String SESSION_PREFIX = KEY_PREFIX + "session:";
	static final String PAIR_PREFIX = KEY_PREFIX + "pair:";
	static final String QUEUE_SUFFIX = ":queue";
	static final String SHOWN_SUFFIX = ":shown";

	private static final DefaultRedisScript<Long> ISSUE_SCRIPT = script("redis/play/issue.lua");
	private static final DefaultRedisScript<Long> CONSUME_SCRIPT = script("redis/play/consume.lua");
	private static final DefaultRedisScript<Long> COMPLETE_SCRIPT = script("redis/play/complete.lua");

	private final StringRedisTemplate redis;
	private final PlaySessionProperties properties;
	private final PairIdGenerator pairIds;
	private final Clock clock;

	@Autowired
	public RedisPlaySessionStore(StringRedisTemplate redis, PlaySessionProperties properties, Clock clock) {
		this(redis, properties, new PairIdGenerator(), clock);
	}

	RedisPlaySessionStore(StringRedisTemplate redis, PlaySessionProperties properties, PairIdGenerator pairIds, Clock clock) {
		this.redis = redis;
		this.properties = properties;
		this.pairIds = pairIds;
		this.clock = clock;
	}

	@Override
	public void create(PlaySessionState state) {
		String key = sessionKey(state.sessionId());
		Map<String, String> hash = state.toHash();
		redis.execute(new SessionCallback<List<Object>>() {
			@Override
			@SuppressWarnings({"unchecked", "rawtypes"})
			public List<Object> execute(RedisOperations operations) throws DataAccessException {
				operations.multi();
				operations.opsForHash().putAll(key, hash);
				operations.expire(key, properties.sessionTtl());
				return operations.exec();
			}
		});
	}

	@Override
	public Optional<PlaySessionState> find(String sessionId) {
		Map<Object, Object> entries = redis.opsForHash().entries(sessionKey(sessionId));
		if (entries == null || entries.isEmpty()) {
			return Optional.empty();
		}
		Map<String, String> hash = new HashMap<>();
		entries.forEach((field, value) -> hash.put(String.valueOf(field), String.valueOf(value)));
		return Optional.of(PlaySessionState.fromHash(sessionId, hash));
	}

	@Override
	public IssueResult issue(String sessionId, List<DrawnPair> pairs) {
		if (pairs == null || pairs.isEmpty()) {
			return new IssueResult(IssueStatus.ISSUED, List.of());
		}
		// Redis에는 epoch millis로 저장하므로 Java 쪽 값도 같은 정밀도로 맞춘다. 안 맞추면 peek 결과와 equals가 어긋난다.
		Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
		List<IssuedPair> candidates = new ArrayList<>(pairs.size());
		List<String> keys = new ArrayList<>(3 + pairs.size());
		keys.add(sessionKey(sessionId));
		keys.add(queueKey(sessionId));
		keys.add(shownKey(sessionId));
		List<String> args = new ArrayList<>(4 + pairs.size() * 6);
		args.add(Long.toString(properties.sessionTtl().toSeconds()));
		args.add(Integer.toString(properties.maxPrefetch()));
		args.add(Long.toString(now.toEpochMilli()));
		args.add(sessionId);
		for (DrawnPair drawn : pairs) {
			IssuedPair pair = IssuedPair.of(pairIds.next(), drawn, now);
			candidates.add(pair);
			keys.add(pairKey(pair.pairId()));
			args.add(pair.pairId());
			args.add(Long.toString(pair.leftArtworkId()));
			args.add(Long.toString(pair.rightArtworkId()));
			args.add(pair.goldStandard() ? "1" : "0");
			args.add(pair.band().name());
			args.add(Integer.toString(pair.position()));
		}

		Long code = redis.execute(ISSUE_SCRIPT, keys, args.toArray());
		long result = code == null ? -2 : code;
		IssueStatus status = IssueStatus.fromCode(result);
		if (status != IssueStatus.ISSUED) {
			return IssueResult.failed(status);
		}
		return new IssueResult(status, candidates.subList(0, (int) result));
	}

	@Override
	public List<IssuedPair> peek(String sessionId, int count) {
		if (count <= 0) {
			return List.of();
		}
		List<String> pairIdsInQueue = redis.opsForList().range(queueKey(sessionId), 0, count - 1L);
		if (pairIdsInQueue == null || pairIdsInQueue.isEmpty()) {
			return List.of();
		}
		List<IssuedPair> pairs = new ArrayList<>(pairIdsInQueue.size());
		for (String pairId : pairIdsInQueue) {
			Map<Object, Object> entries = redis.opsForHash().entries(pairKey(pairId));
			if (entries == null || entries.isEmpty()) {
				// Pair Hash만 사라진 비정상 상태. 큐에서 정리하고 넘어간다.
				redis.opsForList().remove(queueKey(sessionId), 0, pairId);
				continue;
			}
			pairs.add(toIssuedPair(pairId, entries));
		}
		return pairs;
	}

	@Override
	public Set<Long> shownArtworkIds(String sessionId) {
		Set<String> members = redis.opsForSet().members(shownKey(sessionId));
		if (members == null || members.isEmpty()) {
			return Set.of();
		}
		Set<Long> ids = new HashSet<>(members.size());
		for (String member : members) {
			ids.add(Long.parseLong(member));
		}
		return ids;
	}

	@Override
	public ConsumeResult consume(String sessionId, String pairId) {
		Long code = redis.execute(
				CONSUME_SCRIPT,
				List.of(pairKey(pairId), sessionKey(sessionId), queueKey(sessionId), shownKey(sessionId)),
				sessionId,
				Long.toString(properties.sessionTtl().toSeconds()),
				pairId
		);
		return ConsumeResult.fromCode(code == null ? -2 : code);
	}

	@Override
	public CompleteResult complete(String sessionId) {
		Long code = redis.execute(
				COMPLETE_SCRIPT,
				List.of(sessionKey(sessionId), queueKey(sessionId), shownKey(sessionId)),
				Long.toString(properties.completedTtl().toSeconds()),
				PAIR_PREFIX
		);
		return CompleteResult.fromCode(code == null ? -2 : code);
	}

	@Override
	public void touch(String sessionId) {
		redis.expire(sessionKey(sessionId), properties.sessionTtl());
		redis.expire(queueKey(sessionId), properties.sessionTtl());
		redis.expire(shownKey(sessionId), properties.sessionTtl());
		List<String> queued = redis.opsForList().range(queueKey(sessionId), 0, -1);
		if (queued != null) {
			for (String pairId : queued) {
				redis.expire(pairKey(pairId), properties.sessionTtl());
			}
		}
	}

	static String sessionKey(String sessionId) {
		return SESSION_PREFIX + sessionId;
	}

	static String queueKey(String sessionId) {
		return SESSION_PREFIX + sessionId + QUEUE_SUFFIX;
	}

	static String shownKey(String sessionId) {
		return SESSION_PREFIX + sessionId + SHOWN_SUFFIX;
	}

	static String pairKey(String pairId) {
		return PAIR_PREFIX + pairId;
	}

	private static IssuedPair toIssuedPair(String pairId, Map<Object, Object> entries) {
		return new IssuedPair(
				pairId,
				Long.parseLong(String.valueOf(entries.get("a"))),
				Long.parseLong(String.valueOf(entries.get("b"))),
				"1".equals(String.valueOf(entries.get("gold"))),
				GapBand.valueOf(String.valueOf(entries.get("band"))),
				Integer.parseInt(String.valueOf(entries.get("position"))),
				Instant.ofEpochMilli(Long.parseLong(String.valueOf(entries.get("issuedAt"))))
		);
	}

	private static DefaultRedisScript<Long> script(String location) {
		DefaultRedisScript<Long> script = new DefaultRedisScript<>();
		script.setLocation(new ClassPathResource(location));
		script.setResultType(Long.class);
		return script;
	}
}
