package com.ssafy.aicc.mentoring.remote;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.MentorFragments.Candidates;
import com.ssafy.aicc.common.composition.MentorFragments.CreatorDetail;
import com.ssafy.aicc.common.composition.MentorFragments.Details;
import com.ssafy.aicc.common.composition.MentorFragments.DetailsRequest;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.mentoring.port.MentorEvaluation;
import com.ssafy.aicc.mentoring.port.MentoringAccounts;
import com.ssafy.aicc.mentoring.port.MentoringArtworks;

/**
 * mentoring-service 의 원격 포트(6단계 정책 2) — 계정 상태·지갑은 Identity, 성적·대표작은 Evaluation, 작품 썸네일은 Artwork 내부
 * API 로 받는다. app 단독이면 끄고 app 이 같은 프로세스 구현을 준다({@code aicc.mentoring.remote.enabled}).
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "aicc.mentoring.remote", name = "enabled", havingValue = "true")
class MentoringRemoteConfiguration {

	/** Artwork 요약 배치 상한({@code ArtworkInternalController.MAX_BATCH}) */
	private static final int ARTWORK_BATCH = 100;

	private static final ParameterizedTypeReference<ApiResponse<Map<String, Object>>> USER =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<Candidates>> CANDIDATES =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<Details>> DETAILS =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<SummaryList>> SUMMARIES =
			new ParameterizedTypeReference<>() {};

	@Bean
	MentoringAccounts remoteMentoringAccounts(
			@Value("${aicc.mentoring.remote.identity-base-url:}") String baseUrl,
			@Value("${aicc.mentoring.remote.internal-key:}") String key,
			@Value("${aicc.mentoring.remote.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.mentoring.remote.read-timeout:3s}") Duration readTimeout
	) {
		RestClient client = client("IDENTITY_SERVICE_BASE_URL", baseUrl, key, connectTimeout, readTimeout);
		return userId -> {
			Map<String, Object> data;
			try {
				ApiResponse<Map<String, Object>> body = client.get().uri("/internal/v1/users/{id}", userId)
						.header("X-Trace-Id", TraceIdContext.currentOrCreate())
						.retrieve().body(USER);
				data = body == null ? null : body.data();
			} catch (RestClientResponseException rejected) {
				if (rejected.getStatusCode().value() == 404 && "USER_NOT_FOUND".equals(PermanentRejections.code(rejected))) {
					throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
				}
				throw accountUnavailable();
			} catch (RestClientException failure) {
				throw accountUnavailable();
			}
			if (data == null || data.get("status") == null) {
				throw accountUnavailable();
			}
			if (!"ACTIVE".equals(String.valueOf(data.get("status")))) {
				throw new BusinessException(CommonErrorCode.FORBIDDEN);
			}
			Object wallet = data.get("walletAddress");
			return new MentoringAccounts.Account(userId, wallet == null ? null : String.valueOf(wallet));
		};
	}

	@Bean
	MentorEvaluation remoteMentorEvaluation(
			@Value("${aicc.mentoring.remote.evaluation-base-url:}") String baseUrl,
			@Value("${aicc.mentoring.remote.internal-key:}") String key,
			@Value("${aicc.mentoring.remote.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.mentoring.remote.read-timeout:3s}") Duration readTimeout
	) {
		RestClient client = client("EVALUATION_SERVICE_BASE_URL", baseUrl, key, connectTimeout, readTimeout);
		return new MentorEvaluation() {
			@Override
			public List<Long> qualifiedCreators(Long styleTagId) {
				try {
					ApiResponse<Candidates> body = client.get()
							.uri(builder -> builder.path("/internal/v1/evaluation/mentor-candidates")
									.queryParamIfPresent("styleTagId", java.util.Optional.ofNullable(styleTagId))
									.build())
							.header("X-Trace-Id", TraceIdContext.currentOrCreate())
							.retrieve().body(CANDIDATES);
					if (body == null || body.data() == null || body.data().creatorIds() == null) {
						throw evaluationUnavailable();
					}
					return body.data().creatorIds();
				} catch (RestClientException failure) {
					throw evaluationUnavailable();
				}
			}

			@Override
			public List<CreatorDetail> details(
					List<Long> creatorIds, long viewerId, Long styleTagId, int perCreator, boolean badges) {
				if (creatorIds.isEmpty()) {
					return List.of();
				}
				try {
					ApiResponse<Details> body = client.post()
							.uri("/internal/v1/evaluation/mentor-details:batch-get")
							.header("X-Trace-Id", TraceIdContext.currentOrCreate())
							.body(new DetailsRequest(creatorIds, viewerId, styleTagId, perCreator, badges))
							.retrieve().body(DETAILS);
					if (body == null || body.data() == null || body.data().items() == null) {
						throw evaluationUnavailable();
					}
					return body.data().items();
				} catch (RestClientException failure) {
					throw evaluationUnavailable();
				}
			}
		};
	}

	@Bean
	MentoringArtworks remoteMentoringArtworks(
			@Value("${aicc.mentoring.remote.artwork-base-url:}") String baseUrl,
			@Value("${aicc.mentoring.remote.internal-key:}") String key,
			@Value("${aicc.mentoring.remote.connect-timeout:1s}") Duration connectTimeout,
			@Value("${aicc.mentoring.remote.read-timeout:3s}") Duration readTimeout
	) {
		RestClient client = client("ARTWORK_SERVICE_BASE_URL", baseUrl, key, connectTimeout, readTimeout);
		return artworkIds -> {
			List<Long> ids = new ArrayList<>(new java.util.LinkedHashSet<>(artworkIds));
			Map<Long, MentoringArtworks.Artwork> found = new HashMap<>();
			for (int from = 0; from < ids.size(); from += ARTWORK_BATCH) {
				List<Long> chunk = ids.subList(from, Math.min(ids.size(), from + ARTWORK_BATCH));
				ApiResponse<SummaryList> body = client.post()
						.uri("/internal/v1/artworks/summaries:batch-get")
						.header("X-Trace-Id", TraceIdContext.currentOrCreate())
						.body(Map.of("artworkIds", chunk))
						.retrieve().body(SUMMARIES);
				if (body == null || body.data() == null || body.data().items() == null) {
					throw new IllegalStateException("Artwork returned no summaries");
				}
				for (Summary summary : body.data().items()) {
					long id = Long.parseLong(summary.artworkId());
					found.put(id, new MentoringArtworks.Artwork(id,
							summary.thumbObjectKey() != null ? summary.thumbObjectKey() : summary.imageObjectKey(),
							summary.width(), summary.height()));
				}
			}
			return found;
		};
	}

	static RestClient client(String name, String baseUrl, String key, Duration connectTimeout, Duration readTimeout) {
		URI uri = baseUrl == null || baseUrl.isBlank() ? null : URI.create(baseUrl);
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException(name + " must be an HTTP(S) URL");
		}
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for mentoring lookups");
		}
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(connectTimeout).build());
		factory.setReadTimeout(readTimeout);
		return RestClient.builder().baseUrl(uri.toString())
				.defaultHeader("X-Internal-Api-Key", key).requestFactory(factory).build();
	}

	private static BusinessException accountUnavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 계정 정보를 확인할 수 없습니다.");
	}

	private static BusinessException evaluationUnavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 멘토 성적을 확인할 수 없습니다.");
	}

	/** Artwork {@code ArtworkSummaryQuery.Summary} 중 Mentoring 이 쓰는 필드 */
	record Summary(String artworkId, String imageObjectKey, String thumbObjectKey, Integer width, Integer height) {
	}

	record SummaryList(List<Summary> items) {
	}
}
