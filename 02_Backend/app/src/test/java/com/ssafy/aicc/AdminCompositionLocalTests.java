package com.ssafy.aicc;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/** app 단독: 관리자 조회 조각을 각 모듈 조회에서 같은 프로세스로 받는다(결정 #37) */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AdminCompositionLocalTests extends AdminCompositionTestSupport {

	@Test
	void composesTheUserRow() throws Exception {
		assertUserRowIsComposed();
	}

	@Test
	void composesTheDashboard() throws Exception {
		assertDashboardIsComposed();
	}

	@Test
	void togglesAStyleThroughArtwork() throws Exception {
		assertStyleToggleGoesThroughArtwork();
	}
}
