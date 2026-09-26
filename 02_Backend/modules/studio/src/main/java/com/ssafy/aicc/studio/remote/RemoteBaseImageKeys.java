package com.ssafy.aicc.studio.remote;

import java.util.Optional;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.studio.application.BaseImageKeyPort;

/**
 * 기준 그림의 저장 키를 Artwork 내부 API({@code GET /internal/v1/artworks/{id}/summary})로 묻는다.
 *
 * <p>MSA 에서는 studio-service 가 {@code artworks} 를 직접 볼 수 없다. app 안에서는
 * {@code JdbcBaseImageKeyAdapter} 가 같은 일을 SQL 로 한다.
 *
 * <p><b>비어 있는 값을 돌려주는 쪽으로 실패한다.</b> 기준 그림은 부속이라, 못 찾았다고 생성을 막으면
 * 사용자가 이유를 모른 채 튕긴다 — 그냥 새로 그린다. 남의 작품·없는 작품·Artwork 장애가 전부 여기로 떨어진다.
 * 같은 이유로 {@code RemoteGeneratedArtworkStates} 와 달리 503 을 올리지 않는다.
 */
class RemoteBaseImageKeys implements BaseImageKeyPort {

	private static final ParameterizedTypeReference<ApiResponse<Summary>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RemoteBaseImageKeys(RestClient client) {
		this.client = client;
	}

	@Override
	public Optional<String> objectKeyOf(String workId, long ownerId) {
		if (workId == null || workId.isBlank()) {
			return Optional.empty();
		}
		long id;
		try {
			id = Long.parseLong(workId.trim());
		} catch (NumberFormatException exception) {
			// 화면이 목 데이터의 `fake-1` 같은 값을 보낼 수 있다. 거절이 아니라 무시다.
			return Optional.empty();
		}
		Summary summary = fetch(id);
		if (summary == null || summary.imageObjectKey() == null || summary.imageObjectKey().isBlank()) {
			return Optional.empty();
		}
		/* **작성자를 확인한다.** 없으면 순차 id 를 찍어 남의 비공개 작품을 기준으로 삼을 수 있고,
		   그러면 그 구도가 새 그림에 그대로 남는다. app 쪽 어댑터는 이 검사를 WHERE 절로 한다 */
		if (!String.valueOf(ownerId).equals(summary.creatorId())) {
			return Optional.empty();
		}
		return Optional.of(summary.imageObjectKey());
	}

	private Summary fetch(long artworkId) {
		try {
			ApiResponse<Summary> response = client.get()
					.uri("/internal/v1/artworks/{artworkId}/summary", artworkId)
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.retrieve()
					.body(RESPONSE_TYPE);
			return response == null ? null : response.data();
		} catch (RestClientException exception) {
			// 없는 작품이면 404 다. 장애와 구분하지 않는다 — 어느 쪽이든 새로 그리면 된다.
			return null;
		}
	}

	/** 내부 API 응답 중 여기서 쓰는 두 칸만 받는다. 나머지는 Jackson 이 무시한다 */
	private record Summary(String creatorId, String imageObjectKey) {
	}
}
