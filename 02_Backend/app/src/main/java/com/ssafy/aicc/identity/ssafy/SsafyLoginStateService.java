package com.ssafy.aicc.identity.ssafy;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
class SsafyLoginStateService {

	static final Duration TTL = Duration.ofMinutes(5);
	private static final String KEY_PREFIX = "auth:ssafy:state:";

	private final StringRedisTemplate redisTemplate;
	private final ObjectMapper objectMapper;
	private final SecureRandom secureRandom = new SecureRandom();

	SsafyLoginStateService(StringRedisTemplate redisTemplate, ObjectMapper objectMapper) {
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
	}

	String create(String nickname, boolean rememberMe) {
		byte[] bytes = new byte[32];
		secureRandom.nextBytes(bytes);
		String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		try {
			redisTemplate.opsForValue().set(
					KEY_PREFIX + state,
					objectMapper.writeValueAsString(new SsafyLoginState(nickname, rememberMe)),
					TTL
			);
			return state;
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("Failed to serialize SSAFY login state", exception);
		}
	}

	Optional<SsafyLoginState> consume(String state) {
		String value = redisTemplate.opsForValue().getAndDelete(KEY_PREFIX + state);
		if (value == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(objectMapper.readValue(value, SsafyLoginState.class));
		} catch (JsonProcessingException exception) {
			return Optional.empty();
		}
	}
}
