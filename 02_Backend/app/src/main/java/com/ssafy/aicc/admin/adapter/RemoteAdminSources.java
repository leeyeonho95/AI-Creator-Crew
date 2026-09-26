package com.ssafy.aicc.admin.adapter;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.admin.service.AdminSources;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUser;
import com.ssafy.aicc.common.composition.AdminFragments.AdminUserPage;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkOverview;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.ArtworkStyleStats;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorks;
import com.ssafy.aicc.common.composition.AdminFragments.CreatorWorksList;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationOverview;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStat;
import com.ssafy.aicc.common.composition.AdminFragments.EvaluationStyleStats;
import com.ssafy.aicc.common.composition.AdminFragments.StudioOverview;
import com.ssafy.aicc.common.composition.AdminFragments.UserIds;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStats;
import com.ssafy.aicc.common.composition.AdminFragments.VoterStatsList;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.composition.CompositionCalls;
import com.ssafy.aicc.composition.CompositionRemoteClients;

/**
 * MSA 스택: 관리자 화면 조각을 주인 서비스 내부 API 로 받는다(결정 #37 §3). 조각은 읽기 전용이고, 화풍 켜고 끄기만 Artwork 에 쓰기를 맡긴다.
 *
 * <p>4xx 를 그대로 넘기는 것은 둘뿐이다 — 한 명 조회의 404 {@code USER_NOT_FOUND}(빈 값)와 화풍 켜고 끄기의 404
 * {@code RESOURCE_NOT_FOUND}(화풍이 아니다). 둘 다 오류 본문의 코드까지 맞아야 한다 — 경로가 없어 난 404 는 "응답하지 않음"이다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
class RemoteAdminSources implements AdminSources {

	private static final ParameterizedTypeReference<ApiResponse<AdminUserPage>> USER_PAGE = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<AdminUser>> USER = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<CreatorWorksList>> WORKS = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<VoterStatsList>> VOTERS = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<ArtworkOverview>> ARTWORK_OVERVIEW =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<EvaluationOverview>> EVALUATION_OVERVIEW =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<StudioOverview>> STUDIO_OVERVIEW =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<ArtworkStyleStats>> ARTWORK_STYLES =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<EvaluationStyleStats>> EVALUATION_STYLES =
			new ParameterizedTypeReference<>() {};

	private final CompositionRemoteClients clients;

	RemoteAdminSources(CompositionRemoteClients clients) {
		this.clients = clients;
	}

	@Override
	public AdminUserPage users(String keyword, String status, int limit) {
		StringBuilder uri = new StringBuilder("/internal/v1/admin/users?limit={limit}");
		if (keyword != null && !keyword.isBlank()) {
			uri.append("&keyword={keyword}");
		}
		if (status != null) {
			uri.append("&status={status}");
		}
		Object[] variables = Stream.of(limit, keyword != null && !keyword.isBlank() ? keyword : null, status)
				.filter(Objects::nonNull).toArray();
		return CompositionCalls.get(clients.identity(), uri.toString(), USER_PAGE, variables);
	}

	@Override
	public AdminUserPage sanctioned(int limit) {
		return CompositionCalls.get(clients.identity(), "/internal/v1/admin/users?sanctioned=true&limit={limit}",
				USER_PAGE, limit);
	}

	@Override
	public Optional<AdminUser> user(long userId) {
		try {
			ApiResponse<AdminUser> response = clients.identity().get().uri("/internal/v1/admin/users/{id}", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(USER);
			if (response == null || response.data() == null) {
				throw CompositionCalls.unavailable();
			}
			return Optional.of(response.data());
		} catch (RestClientResponseException rejected) {
			if (rejected(rejected, 404, "USER_NOT_FOUND")) {
				return Optional.empty();
			}
			throw CompositionCalls.unavailable();
		} catch (RestClientException failure) {
			throw CompositionCalls.unavailable();
		}
	}

	@Override
	public List<CreatorWorks> works(List<Long> userIds) {
		return CompositionCalls.post(clients.artwork(), "/internal/v1/admin/creator-stats", new UserIds(userIds), WORKS)
				.items();
	}

	@Override
	public List<VoterStats> voters(List<Long> userIds) {
		return CompositionCalls.post(clients.evaluation(), "/internal/v1/admin/voter-stats", new UserIds(userIds), VOTERS)
				.items();
	}

	@Override
	public ArtworkOverview artworkOverview(Instant since) {
		return CompositionCalls.get(clients.artwork(), "/internal/v1/admin/artwork-overview?since={since}",
				ARTWORK_OVERVIEW, since.toString());
	}

	@Override
	public long sessionsSince(Instant since) {
		return CompositionCalls.get(clients.evaluation(), "/internal/v1/admin/evaluation-overview?since={since}",
				EVALUATION_OVERVIEW, since.toString()).sessions();
	}

	@Override
	public long generatesSince(Instant since) {
		return CompositionCalls.get(clients.studio(), "/internal/v1/admin/studio-overview?since={since}",
				STUDIO_OVERVIEW, since.toString()).generates();
	}

	@Override
	public List<ArtworkStyleStat> artworkStyles(Long styleId) {
		return (styleId == null
				? CompositionCalls.get(clients.artwork(), "/internal/v1/admin/artwork-style-stats", ARTWORK_STYLES)
				: CompositionCalls.get(clients.artwork(), "/internal/v1/admin/artwork-style-stats?styleId={id}",
						ARTWORK_STYLES, styleId)).items();
	}

	@Override
	public List<EvaluationStyleStat> evaluationStyles(Long styleId) {
		return (styleId == null
				? CompositionCalls.get(clients.evaluation(), "/internal/v1/admin/evaluation-style-stats", EVALUATION_STYLES)
				: CompositionCalls.get(clients.evaluation(), "/internal/v1/admin/evaluation-style-stats?styleId={id}",
						EVALUATION_STYLES, styleId)).items();
	}

	@Override
	public void setStyleActive(long styleId, boolean active) {
		try {
			clients.artwork().post().uri("/internal/v1/admin/styles/{id}/active", styleId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(Map.of("active", active))
					.retrieve().toBodilessEntity();
		} catch (RestClientResponseException rejected) {
			if (rejected(rejected, 404, "RESOURCE_NOT_FOUND")) {
				throw new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND);
			}
			throw CompositionCalls.unavailable();
		} catch (RestClientException failure) {
			throw CompositionCalls.unavailable();
		}
	}

	/** 상태 코드와 오류 본문의 코드가 둘 다 맞을 때만 그 뜻으로 읽는다 */
	private static boolean rejected(RestClientResponseException rejected, int status, String code) {
		return rejected.getStatusCode().value() == status
				&& rejected.getResponseBodyAsString().replace(" ", "").contains("\"code\":\"" + code + "\"");
	}
}
