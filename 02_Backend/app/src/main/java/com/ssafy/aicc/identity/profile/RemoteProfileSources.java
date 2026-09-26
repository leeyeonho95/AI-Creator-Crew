package com.ssafy.aicc.identity.profile;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.composition.MentorFragments.MentoringProfile;
import com.ssafy.aicc.common.composition.MentorFragments.SettingsPatch;
import com.ssafy.aicc.common.composition.ProfileFragments.ArtworkProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.EvaluationProfile;
import com.ssafy.aicc.common.composition.ProfileFragments.ProfileCard;
import com.ssafy.aicc.common.error.PermanentRejections;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.composition.CompositionCalls;
import com.ssafy.aicc.composition.CompositionRemoteClients;

/**
 * MSA 스택: 프로필 조각을 주인 서비스 내부 API 로 받는다(결정 #37 §5). 4xx 를 그대로 넘기는 것은 사람 카드의 404
 * {@code USER_NOT_FOUND}(빈 값) 하나다 — 오류 코드까지 맞아야 한다. 경로가 없어 난 404 는 "응답하지 않음"(503)이다.
 */
@Component
@ConditionalOnProperty(prefix = "aicc.composition.remote", name = "enabled", havingValue = "true")
class RemoteProfileSources implements ProfileSources {

	private static final ParameterizedTypeReference<ApiResponse<ProfileCard>> CARD = new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<EvaluationProfile>> EVALUATION =
			new ParameterizedTypeReference<>() {};
	private static final ParameterizedTypeReference<ApiResponse<ArtworkProfile>> ARTWORK =
			new ParameterizedTypeReference<>() {};

	private static final ParameterizedTypeReference<ApiResponse<Qualification>> QUALIFICATION =
			new ParameterizedTypeReference<>() {};

	private static final ParameterizedTypeReference<ApiResponse<MentoringProfile>> MENTORING =
			new ParameterizedTypeReference<>() {};

	private final CompositionRemoteClients clients;

	RemoteProfileSources(CompositionRemoteClients clients) {
		this.clients = clients;
	}

	@Override
	public Optional<ProfileCard> card(long userId) {
		try {
			ApiResponse<ProfileCard> response = clients.identity().get()
					.uri("/internal/v1/users/{id}/profile-card", userId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve().body(CARD);
			if (response == null || response.data() == null) {
				throw CompositionCalls.unavailable();
			}
			return Optional.of(response.data());
		} catch (RestClientResponseException rejected) {
			if (rejected.getStatusCode().value() == 404 && "USER_NOT_FOUND".equals(PermanentRejections.code(rejected))) {
				return Optional.empty();
			}
			throw CompositionCalls.unavailable();
		} catch (RestClientException failure) {
			throw CompositionCalls.unavailable();
		}
	}

	@Override
	public EvaluationProfile evaluation(long userId, int best) {
		return CompositionCalls.get(clients.evaluation(), "/internal/v1/users/{id}/evaluation-profile?best={best}",
				EVALUATION, userId, best);
	}

	@Override
	public boolean qualifiedByRecord(long userId) {
		return CompositionCalls.get(clients.evaluation(), "/internal/v1/users/{id}/mentor-qualification", QUALIFICATION,
				userId).qualifiedByRecord();
	}

	@Override
	public ArtworkProfile artwork(long userId, int recent, List<Long> picked) {
		if (picked.isEmpty()) {
			return CompositionCalls.get(clients.artwork(), "/internal/v1/users/{id}/artwork-profile?recent={recent}",
					ARTWORK, userId, recent);
		}
		String ids = picked.stream().map(String::valueOf).collect(Collectors.joining(","));
		return CompositionCalls.get(clients.artwork(),
				"/internal/v1/users/{id}/artwork-profile?recent={recent}&ids={ids}", ARTWORK, userId, recent, ids);
	}

	@Override
	public MentoringProfile mentoring(long userId) {
		return CompositionCalls.get(clients.mentoring(), "/internal/v1/users/{id}/mentoring-profile", MENTORING, userId);
	}

	@Override
	public MentoringProfile updateMentorSettings(long userId, SettingsPatch patch) {
		return CompositionCalls.patch(clients.mentoring(), "/internal/v1/users/{id}/mentor-settings", patch, MENTORING,
				userId);
	}

	private record Qualification(boolean qualifiedByRecord) {
	}
}
