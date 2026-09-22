package com.ssafy.aicc.artwork.adapter;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.artwork.service.AiAnalysisResultCache;

/**
 * {@link AiAnalysisResultCache} 의 Redis 구현. 키 접두어는 {@code aicc:ai:analysis:}.
 *
 * <p>ML 이 준 <b>원문 JSON 을 그대로</b> 담는다. 레코드로 직렬화해 두면 응답에 필드가 늘 때
 * 캐시에 남은 옛 값이 조용히 빈 칸이 되는데, 원문을 두면 읽을 때 그때의 규칙으로 다시 푼다.
 *
 * <p><b>어떤 실패도 밖으로 내보내지 않는다.</b> Redis 가 죽었거나 값이 깨졌으면 캐시가 없는
 * 것과 같게 다룬다. 여기서 던지면 캐시 때문에 업로드가 실패하는데, 그건 이 장치가 있기 전보다
 * 나쁘다.
 */
@Repository
public class RedisAiAnalysisResultCache implements AiAnalysisResultCache {

	private static final Logger log = LoggerFactory.getLogger(RedisAiAnalysisResultCache.class);

	static final String KEY_PREFIX = "aicc:ai:analysis:";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final Duration ttl;

	public RedisAiAnalysisResultCache(
			StringRedisTemplate redis,
			ObjectMapper objectMapper,
			@Value("${aicc.ai.result-cache-ttl:1h}") Duration ttl
	) {
		this.redis = redis;
		this.objectMapper = objectMapper;
		this.ttl = ttl;
	}

	@Override
	public Optional<AiAnalysisResult> find(String imageSha256) {
		if (imageSha256 == null || imageSha256.isBlank()) return Optional.empty();
		String payload;
		try {
			payload = redis.opsForValue().get(key(imageSha256));
		} catch (DataAccessException exception) {
			log.warn("AI 분석 캐시 조회 실패 — 그대로 분석한다. sha256={}", imageSha256, exception);
			return Optional.empty();
		}
		if (payload == null || payload.isBlank()) return Optional.empty();
		try {
			JsonNode raw = objectMapper.readTree(payload);
			if (raw == null || !raw.isObject()) return Optional.empty();
			return Optional.of(new AiAnalysisResult(objectMapper.treeToValue(raw, AiAnalysisResponse.class), raw));
		} catch (JacksonException exception) {
			log.warn("AI 분석 캐시가 깨졌다 — 그대로 분석한다. sha256={}", imageSha256, exception);
			return Optional.empty();
		}
	}

	@Override
	public void put(String imageSha256, AiAnalysisResult result) {
		if (imageSha256 == null || imageSha256.isBlank() || result == null || result.rawPayload() == null) return;
		try {
			redis.opsForValue().set(key(imageSha256), result.rawPayload().toString(), ttl);
		} catch (DataAccessException exception) {
			log.warn("AI 분석 캐시 저장 실패 — 다음에 다시 분석한다. sha256={}", imageSha256, exception);
		}
	}

	private static String key(String imageSha256) {
		return KEY_PREFIX + imageSha256;
	}
}
