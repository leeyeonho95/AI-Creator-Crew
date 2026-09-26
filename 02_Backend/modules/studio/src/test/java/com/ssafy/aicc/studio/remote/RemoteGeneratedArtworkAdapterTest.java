package com.ssafy.aicc.studio.remote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.studio.application.GeneratedArtworkPort.StoreGeneratedArtwork;
import com.ssafy.aicc.studio.application.GeneratedObjectMissingException;

/**
 * Artwork 등록 응답 분류. 409 {@code CONFLICT}(객체가 실제로 없다)만 잡을 {@code STORAGE_MISSING} 으로 닫고, 코드가 다른 409 와
 * MinIO 일시 장애의 503 은 그대로 던져 재시도하게 한다.
 */
class RemoteGeneratedArtworkAdapterTest {

	private MockRestServiceServer server;
	private RemoteGeneratedArtworkAdapter adapter;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl("http://artwork");
		server = MockRestServiceServer.bindTo(builder).build();
		adapter = new RemoteGeneratedArtworkAdapter(builder.build());
	}

	@Test
	void conflictCodeMeansTheObjectIsGone() {
		server.expect(requestTo("http://artwork/internal/v1/artworks/generated"))
				.andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
						.body("{\"code\":\"CONFLICT\",\"message\":\"generated image is unavailable\"}"));

		assertThatThrownBy(() -> adapter.store(command())).isInstanceOf(GeneratedObjectMissingException.class);
	}

	@Test
	void anotherConflictOrAMinioOutageIsRetried() {
		server.expect(requestTo("http://artwork/internal/v1/artworks/generated"))
				.andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
						.body("{\"code\":\"IDEMPOTENCY_CONFLICT\"}"));
		server.expect(requestTo("http://artwork/internal/v1/artworks/generated"))
				.andRespond(withStatus(HttpStatus.CONFLICT).body("<html>proxy</html>"));
		server.expect(requestTo("http://artwork/internal/v1/artworks/generated"))
				.andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).contentType(MediaType.APPLICATION_JSON)
						.body("{\"code\":\"EXTERNAL_SERVICE_UNAVAILABLE\"}"));
		server.expect(requestTo("http://artwork/internal/v1/artworks/generated"))
				.andRespond(withSuccess("{\"data\":{\"artworkId\":7,\"reused\":false}}", MediaType.APPLICATION_JSON));

		for (int i = 0; i < 3; i++) {
			assertThatThrownBy(() -> adapter.store(command()))
					.isInstanceOf(RestClientResponseException.class)
					.isNotInstanceOf(GeneratedObjectMissingException.class);
		}
		assertThat(adapter.store(command()).artworkId()).isEqualTo(7L);
		server.verify();
	}

	private static StoreGeneratedArtwork command() {
		return new StoreGeneratedArtwork(1L, "works/1/x.png", "t", "p", "m", "1", 64, 48);
	}
}
