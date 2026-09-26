package com.ssafy.aicc;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * {@link MyProfileApiTests} 전부를 MSA 스택 모드로 한 번 더 돌린다(결정 #37 §5). app 이 Identity·Artwork·Evaluation 프로필 조각
 * API 를 함께 열고 자기 자신을 실제 HTTP 로 불러 조립한다 — 같은 데이터에서 같은 응답이 나와야 한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"AICC_SERVICE_INTERNAL_KEY=profile-key",
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=profile-key",
		"aicc.composition.internal.enabled=true",
		"aicc.composition.remote.enabled=true",
		"aicc.composition.remote.internal-key=profile-key",
		// 현재 사용자도 Identity 내부 API 로 읽는다(6단계 정책 1)
		"aicc.identity.remote.enabled=true",
		"aicc.identity.remote.internal-key=profile-key"
})
class MyProfileRemoteTests extends MyProfileApiTests {

	private static final int PORT = AdminCompositionTestSupport.freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.composition.remote.identity-base-url", () -> self);
		registry.add("aicc.composition.remote.artwork-base-url", () -> self);
		registry.add("aicc.composition.remote.evaluation-base-url", () -> self);
		registry.add("aicc.composition.remote.studio-base-url", () -> self);
		registry.add("aicc.composition.remote.mentoring-base-url", () -> self);
		registry.add("aicc.identity.remote.base-url", () -> self);
	}
}
