package com.ssafy.aicc.studio.remote;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.trace.TraceIdContext;
import com.ssafy.aicc.studio.application.GeneratedArtworkPort;
import com.ssafy.aicc.studio.application.GeneratedObjectMissingException;

/**
 * 생성물 등록을 Artwork 내부 API({@code POST /internal/v1/artworks/generated})로 부른다(MSA 5단계).
 *
 * <p>409 는 객체를 읽을 수 없다는 뜻이라 다시 불러도 같다 — {@link GeneratedObjectMissingException} 으로 바꿔 잡을
 * 실패로 닫게 한다. 그 밖의 실패(연결·시간 초과·5xx·400)는 그대로 던져 부른 쪽이 같은 객체 키로 다시 부르게 한다.
 * 객체 키가 멱등 키라 다시 불러도 작품은 하나다(결정 #27).
 */
class RemoteGeneratedArtworkAdapter implements GeneratedArtworkPort {

	private static final ParameterizedTypeReference<ApiResponse<Registered>> RESPONSE_TYPE =
			new ParameterizedTypeReference<>() {};

	private final RestClient client;

	RemoteGeneratedArtworkAdapter(RestClient client) {
		this.client = client;
	}

	@Override
	public StoredArtwork store(StoreGeneratedArtwork command) {
		ApiResponse<Registered> response;
		try {
			response = client.post()
					.uri("/internal/v1/artworks/generated")
					.header("X-Trace-Id", TraceIdContext.currentOrCreate())
					.body(new GeneratedRequest(command.creatorId(), command.objectKey(), command.title(),
							command.prompt(), command.modelName(), command.seed(), command.width(), command.height()))
					.retrieve()
					.body(RESPONSE_TYPE);
		} catch (RestClientResponseException exception) {
			if (exception.getStatusCode().value() == 409) {
				throw new GeneratedObjectMissingException(command.objectKey(), exception);
			}
			throw exception;
		}
		if (response == null || response.data() == null || response.data().artworkId() == null) {
			throw new IllegalStateException("artwork internal API returned no registration");
		}
		return new StoredArtwork(response.data().artworkId(), response.data().reused());
	}

	private record GeneratedRequest(
			long creatorId, String objectKey, String title, String prompt, String modelName, String seed,
			Integer width, Integer height) {
	}

	private record Registered(Long artworkId, boolean reused) {
	}
}
