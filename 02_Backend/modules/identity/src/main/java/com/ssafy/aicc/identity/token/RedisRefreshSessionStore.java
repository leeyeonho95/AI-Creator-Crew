package com.ssafy.aicc.identity.token;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RedisRefreshSessionStore implements RefreshSessionStore {

	private static final String KEY_PREFIX = "aicc:auth:refresh:";
	private static final DefaultRedisScript<Long> ROTATE_SCRIPT = new DefaultRedisScript<>("""
			if redis.call('get', KEYS[1]) == ARGV[1] then
			  redis.call('set', KEYS[1], ARGV[2], 'PX', ARGV[3])
			  return 1
			end
			return 0
			""", Long.class);

	private final StringRedisTemplate redisTemplate;

	public RedisRefreshSessionStore(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	@Override
	public void save(RefreshSession session, Duration ttl) {
		redisTemplate.opsForValue().set(key(session.sessionId()), value(session.userId(), session.tokenId()), ttl);
	}

	@Override
	public Optional<RefreshSession> find(String sessionId) {
		String stored = redisTemplate.opsForValue().get(key(sessionId));
		if (stored == null) {
			return Optional.empty();
		}
		int separator = stored.indexOf(':');
		if (separator < 1 || separator == stored.length() - 1) {
			throw new IllegalStateException("Invalid refresh session data");
		}
		return Optional.of(new RefreshSession(
				sessionId,
				Long.valueOf(stored.substring(0, separator)),
				stored.substring(separator + 1)
		));
	}

	@Override
	public boolean rotate(RefreshSession expected, String newTokenId, Duration ttl) {
		Long result = redisTemplate.execute(
				ROTATE_SCRIPT,
				List.of(key(expected.sessionId())),
				value(expected.userId(), expected.tokenId()),
				value(expected.userId(), newTokenId),
				Long.toString(ttl.toMillis())
		);
		return Long.valueOf(1L).equals(result);
	}

	@Override
	public void revoke(String sessionId) {
		redisTemplate.delete(key(sessionId));
	}

	private String key(String sessionId) {
		return KEY_PREFIX + sessionId;
	}

	private String value(Long userId, String tokenId) {
		return userId + ":" + tokenId;
	}
}
