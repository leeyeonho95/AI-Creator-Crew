package com.ssafy.aicc.studio.remote;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.studio.application.GeneratedArtworkStatePort;

/**
 * 생성물 작품 상태를 Artwork 내부 API({@code POST /internal/v1/artworks/summaries:batch-get})로 묻는다(MSA 5단계).
 * 한 번에 100건까지 묻는다 — 목록 상한과 같다. Artwork 를 부를 수 없으면 503 이다(목록이 비어 보이면 만든 그림이
 * 사라진 것처럼 읽힌다).
 */
class RemoteGeneratedArtworkStates implements GeneratedArtworkStatePort {

	/** Artwork 내부 API 의 한 번 상한({@code ArtworkInternalController.MAX_BATCH}) */
	private static final int MAX_BATCH = 100;

	private static final ParameterizedTypeReference<ApiResponse<SummaryList>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RemoteGeneratedArtworkStates(RestClient client) {
		this.client = client;
	}

	@Override
	public Map<Long, ArtworkState> find(Collection<Long> artworkIds) {
		Map<Long, ArtworkState> states = new LinkedHashMap<>();
		List<Long> ids = List.copyOf(artworkIds);
		for (int from = 0; from < ids.size(); from += MAX_BATCH) {
			List<Long> batch = ids.subList(from, Math.min(ids.size(), from + MAX_BATCH));
			for (Summary summary : fetch(batch)) {
				states.put(Long.parseLong(summary.artworkId()), new ArtworkState(summary.status(), summary.hidden()));
			}
		}
		return states;
	}

	private List<Summary> fetch(List<Long> ids) {
		try {
			ApiResponse<SummaryList> response = client.post()
					.uri("/internal/v1/artworks/summaries:batch-get")
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(new BatchGetRequest(ids))
					.retrieve()
					.body(RESPONSE_TYPE);
			if (response == null || response.data() == null || response.data().items() == null) {
				throw unavailable();
			}
			return response.data().items();
		} catch (RestClientException | NumberFormatException exception) {
			throw unavailable();
		}
	}

	private static BusinessException unavailable() {
		return new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE, "지금은 만든 그림을 불러올 수 없습니다.");
	}

	private record BatchGetRequest(List<Long> artworkIds) {
	}

	private record SummaryList(List<Summary> items) {
	}

	private record Summary(String artworkId, String status, boolean hidden) {
	}
}
