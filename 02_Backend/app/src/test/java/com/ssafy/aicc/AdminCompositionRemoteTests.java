package com.ssafy.aicc;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * MSA 스택: 관리자 조회 조각을 주인 서비스 내부 API 로 받는다(결정 #37). app 이 Identity·Artwork·Evaluation·Studio 조각 API 를
 * 함께 열고 자기 자신을 실제 HTTP 로 불러 계약을 왕복으로 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"AICC_SERVICE_INTERNAL_KEY=admin-key",
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=admin-key",
		"aicc.composition.internal.enabled=true",
		"aicc.composition.remote.enabled=true",
		"aicc.composition.remote.internal-key=admin-key"
})
@AutoConfigureMockMvc
class AdminCompositionRemoteTests extends AdminCompositionTestSupport {

	private static final int PORT = freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.composition.remote.identity-base-url", () -> self);
		registry.add("aicc.composition.remote.artwork-base-url", () -> self);
		registry.add("aicc.composition.remote.evaluation-base-url", () -> self);
		registry.add("aicc.composition.remote.studio-base-url", () -> self);
		registry.add("aicc.composition.remote.mentoring-base-url", () -> self);
	}

	@Test
	void composesTheUserRowOverHttp() throws Exception {
		assertUserRowIsComposed();
	}

	@Test
	void composesTheDashboardOverHttp() throws Exception {
		assertDashboardIsComposed();
	}

	@Test
	void togglesAStyleThroughTheArtworkApi() throws Exception {
		assertStyleToggleGoesThroughArtwork();
	}
}
