package com.ssafy.aicc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 개발용 로컬 로그인({@code /api/auth/local/**})과 업무 테스트 화면({@code /dev/**})은 로컬 프로필에서만 열린다(6단계 정책 4). 운영
 * 스택은 {@code prod} 프로필로 뜨므로 핸들러가 없어야 한다 — 키가 새면 누구나 로그인할 수 있는 경로다. 이 테스트는 local 이 아닌
 * 프로필로 app 을 띄워 전부 404 인지 본다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		// application-local.yml 이 주던 값. 운영은 application-prod.yml 이 같은 이름으로 준다
		"aicc.security.local-auth.key=should-not-matter",
		"aicc.security.cors.allowed-origins=http://localhost:5173",
		"aicc.security.csrf.cookie-name=AICC_XSRF_TOKEN",
		"aicc.security.csrf.cookie-path=/",
		"aicc.security.csrf.secure=false",
		"aicc.security.cookie.access-name=AICC_ACCESS_TOKEN",
		"aicc.security.cookie.refresh-name=AICC_REFRESH_TOKEN",
		"aicc.security.cookie.access-path=/",
		"aicc.security.cookie.refresh-path=/api/auth",
		"aicc.security.cookie.secure=false",
		"aicc.security.cookie.same-site=Lax"
})
@ActiveProfiles("cutover-check")
@AutoConfigureMockMvc
class LocalOnlyRoutesTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void doesNotServeLocalLoginOrDevPagesOutsideTheLocalProfile() throws Exception {
		mockMvc.perform(post("/api/auth/local/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"key\":\"should-not-matter\",\"rememberMe\":false}"))
				.andExpect(status().isNotFound());
		for (String path : new String[] {"/dev/auth-test", "/dev/blockchain-test", "/dev/play-test",
				"/dev/assets/test-ui.css", "/dev/studio/ping", "/dev/studio/models-diff"}) {
			mockMvc.perform(get(path)).andExpect(status().isNotFound());
		}
	}
}
