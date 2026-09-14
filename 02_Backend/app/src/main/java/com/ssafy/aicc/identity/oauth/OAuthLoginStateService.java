package com.ssafy.aicc.identity.oauth;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.identity.domain.AuthProvider;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

@Service
public class OAuthLoginStateService {

	public static final Duration TTL = Duration.ofMinutes(5);
	private static final String KEY_PREFIX = "auth:oauth:";

	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;
	private final SecureRandom secureRandom = new SecureRandom();

	public OAuthLoginStateService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	public String create(AuthProvider provider, String nickname, boolean rememberMe) {
		byte[] bytes = new byte[32];
		secureRandom.nextBytes(bytes);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		try {
			redisTemplate.opsForValue().set(
					key(provider, state),
					objectMapper.writeValueAsString(new OAuthLoginState(nickname, rememberMe)),
					TTL
			);
			return state;
		} catch (JacksonException exception) {
			throw new IllegalStateException("Failed to serialize OAuth login state", exception);
		}
	}

	public Optional<OAuthLoginState> consume(AuthProvider provider, String state) {
		String value = redisTemplate.opsForValue().getAndDelete(key(provider, state));
		if (value == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(objectMapper.readValue(value, OAuthLoginState.class));
		} catch (JacksonException exception) {
			return Optional.empty();
		}
	}

	private String key(AuthProvider provider, String state) {
		return KEY_PREFIX + provider.name().toLowerCase(Locale.ROOT) + ":state:" + state;
	}
}
