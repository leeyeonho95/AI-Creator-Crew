package com.ssafy.aicc;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * {@link AccountSuspensionImmediateTests} 를 MSA 스택 모드로 돌린다 — app 이 계정 상태를 Identity 내부 API 로 묻고
 * ({@code aicc.identity.remote.enabled}), 제재도 Identity 내부 API 로 건다. app 이 Identity 내부 API 를 함께 열고 자기 자신을 부른다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
		"aicc.identity.internal-api.enabled=true",
		"aicc.identity.internal-api.key=status-key",
		"aicc.identity.remote.enabled=true",
		"aicc.identity.remote.internal-key=status-key",
		"aicc.identity.sanctions.remote.enabled=true",
		"aicc.identity.sanctions.remote.internal-key=status-key"
})
class AccountSuspensionImmediateRemoteTests extends AccountSuspensionImmediateTests {

	private static final int PORT = AdminCompositionTestSupport.freePort();

	@DynamicPropertySource
	static void port(DynamicPropertyRegistry registry) {
		String self = "http://127.0.0.1:" + PORT;
		registry.add("server.port", () -> PORT);
		registry.add("aicc.identity.remote.base-url", () -> self);
		registry.add("aicc.identity.sanctions.remote.base-url", () -> self);
	}
}
