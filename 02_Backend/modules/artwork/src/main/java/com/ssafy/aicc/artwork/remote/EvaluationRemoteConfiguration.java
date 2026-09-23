package com.ssafy.aicc.artwork.remote;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.artwork.service.MyArtworkQuery;
import com.ssafy.aicc.artwork.service.PromptUnlockLookup;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * artwork-service 에서 Evaluation 값과 프롬프트 열람권을 원격으로 읽는 포트 구현(MSA 3b). app 은 같은 포트를
 * 자기 JDBC 구현으로 채우므로 여기를 켜지 않는다({@code aicc.artwork.evaluation-remote.enabled}).
 *
 * <p><b>실패하면 화면마다 다르게 물러선다.</b> 작품 상세의 Rating 요약은 빈 값으로 보여 주고(작품은 보여야 한다),
 * 프롬프트 열람권은 "안 샀다"로 본다(본문을 잘못 보여 주는 것보다 안전하다). Rating 순 목록·내 출품작 목록·대표 스타일
 * 변경 판정은 대신 줄 값이 없어 503 이다. <b>입력이 틀려 원격이 4xx 로 답하면 그 오류를 그대로 돌려준다</b> — 옛 app 과
 * 같은 응답이어야 하고(잘못된 cursor 는 400), 사용자 잘못을 장애로 적지 않는다(3b 마일스톤 🔴). 부르는 쪽 서비스는
 * 원격을 기다리는 동안 DB 트랜잭션을 열지 않는다({@code ArtworkCatalogService}·{@code MyArtworkService}).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "aicc.artwork.evaluation-remote", name = "enabled", havingValue = "true")
public class EvaluationRemoteConfiguration {

	private static final Logger log = LoggerFactory.getLogger(EvaluationRemoteConfiguration.class);

	/**
	 * 사용자 입력 때문에 원격이 거절한 경우만 그대로 넘긴다 — 잘못된 cursor(400 {@code INVALID_REQUEST})와 상태 충돌
	 * (409 {@code CONFLICT}). 본문의 {@code code} 가 이 목록에 있고 상태 코드와도 맞아야 한다. 그 밖의 4xx(404·405·
	 * 내부 계약 위반 400 등)는 배포·계약이 어긋났다는 뜻이라 null 을 돌려 503 과 경고 로그로 남긴다(3b 수정 검증 🟠).
	 */
	private static BusinessException clientError(RuntimeException cause, ObjectMapper objectMapper) {
		if (!(cause instanceof RestClientResponseException response)) {
			return null;
		}
		try {
			tools.jackson.databind.JsonNode body = objectMapper.readTree(response.getResponseBodyAsString());
			String code = body == null || !body.hasNonNull("code") ? null : body.get("code").asString();
			CommonErrorCode passed = switch (code == null ? "" : code) {
				case "INVALID_REQUEST" -> CommonErrorCode.INVALID_REQUEST;
				case "CONFLICT" -> CommonErrorCode.CONFLICT;
				default -> null;
			};
			if (passed == null || passed.status().value() != response.getStatusCode().value()) {
				return null;
			}
			String message = body.hasNonNull("message") ? body.get("message").asString() : null;
			return message == null ? new BusinessException(passed) : new BusinessException(passed, message);
		} catch (RuntimeException unreadable) {
			return null;
		}
	}

	@Bean
	EvaluationRemoteClient evaluationRemoteClient(
			@Value("${aicc.artwork.evaluation-remote.base-url}") URI baseUrl,
			@Value("${aicc.artwork.evaluation-remote.prompt-unlock-base-url:${aicc.artwork.evaluation-remote.base-url}}")
			URI unlockBaseUrl,
			@Value("${aicc.artwork.internal-api.key:}") String key,
			@Value("${aicc.artwork.evaluation-remote.connect-timeout:2s}") Duration connectTimeout,
			@Value("${aicc.artwork.evaluation-remote.read-timeout:5s}") Duration readTimeout,
			ObjectMapper objectMapper
	) {
		if (baseUrl == null || !("http".equalsIgnoreCase(baseUrl.getScheme())
				|| "https".equalsIgnoreCase(baseUrl.getScheme()))) {
			throw new IllegalStateException("EVALUATION_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for the evaluation remote client");
		}
		if (unlockBaseUrl == null || !("http".equalsIgnoreCase(unlockBaseUrl.getScheme())
				|| "https".equalsIgnoreCase(unlockBaseUrl.getScheme()))) {
			throw new IllegalStateException("PROMPT_UNLOCK_SERVICE_BASE_URL must be an HTTP(S) URL");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return new EvaluationRemoteClient(
				RestClient.builder().baseUrl(baseUrl.toString()).defaultHeader("X-Internal-Api-Key", key)
						.requestFactory(factory).build(),
				RestClient.builder().baseUrl(unlockBaseUrl.toString()).defaultHeader("X-Internal-Api-Key", key)
						.requestFactory(factory).build(),
				objectMapper);
	}

	@Bean
	ArtworkRatingLookup remoteArtworkRatingLookup(EvaluationRemoteClient client, ObjectMapper objectMapper) {
		return new ArtworkRatingLookup() {

			@Override
			public Optional<RatingSummary> findSummary(long artworkId) {
				try {
					return client.rating(artworkId).summary();
				} catch (RuntimeException unavailable) {
					log.warn("Rating 요약을 읽지 못해 빈 값으로 보인다 artworkId={} reason={}", artworkId,
							unavailable.getClass().getSimpleName());
					return Optional.empty();
				}
			}

			@Override
			public boolean hasAnyMatch(long artworkId) {
				try {
					return client.rating(artworkId).hasAnyMatch();
				} catch (RuntimeException unavailable) {
					throw unavailable(unavailable, objectMapper);
				}
			}

			@Override
			public RatedPage findRankEligible(Long styleTagId, List<String> hashtagCodes, String cursor, int limit) {
				try {
					return client.rankEligible(styleTagId, hashtagCodes, cursor, limit);
				} catch (RuntimeException unavailable) {
					throw unavailable(unavailable, objectMapper);
				}
			}
		};
	}

	@Bean
	MyArtworkQuery remoteMyArtworkQuery(EvaluationRemoteClient client, ObjectMapper objectMapper) {
		return (creatorId, styleId, filter, offset, limit) -> {
			try {
				return client.submitted(creatorId, styleId, filter, offset, limit);
			} catch (RuntimeException unavailable) {
				throw unavailable(unavailable, objectMapper);
			}
		};
	}

	@Bean
	PromptUnlockLookup remotePromptUnlockLookup(EvaluationRemoteClient client) {
		return (viewerId, artworkId) -> {
			try {
				return client.unlocked(viewerId, artworkId);
			} catch (RuntimeException unavailable) {
				log.warn("열람권을 확인하지 못해 안 산 것으로 본다 artworkId={} reason={}", artworkId,
						unavailable.getClass().getSimpleName());
				return false;
			}
		};
	}

	private static BusinessException unavailable(RuntimeException cause, ObjectMapper objectMapper) {
		if (cause instanceof BusinessException business) {
			return business;
		}
		BusinessException clientError = clientError(cause, objectMapper);
		if (clientError != null) {
			return clientError;
		}
		log.warn("Evaluation 내부 API 를 부르지 못했다 reason={}", cause.getClass().getSimpleName());
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE);
	}
}
