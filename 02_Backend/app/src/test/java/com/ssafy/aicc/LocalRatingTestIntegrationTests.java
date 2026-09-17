package com.ssafy.aicc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * local 프로필 전용 Rating 검증 도구(`/dev/rating-test`)가 실제 계산기 빈으로 동작하는지 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class LocalRatingTestIntegrationTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void servesLocalTestPageWithoutAuthentication() throws Exception {
		mockMvc.perform(get("/dev/rating-test"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
				.andExpect(content().string(containsString("Rating 로컬 검증")));
	}

	@Test
	void exposesParametersAndTableHash() throws Exception {
		mockMvc.perform(get("/dev/rating/parameters"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.algorithmVersion").value("elo-int-v1"))
				.andExpect(jsonPath("$.data.initialRatingMilli").value(1_000_000))
				.andExpect(jsonPath("$.data.expectedScoreTableSize").value(1_601))
				.andExpect(jsonPath("$.data.expectedScoreTableSha256")
						.value("9cc5b65185f553fdff323841fa4555f8719e5299807a34df1391dd90d56d6cf5"));
	}

	@Test
	void simulatesChainSpecExampleThroughHttp() throws Exception {
		mockMvc.perform(post("/dev/rating/simulate")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"winnerRatingMilli\":1000000,\"winnerMatchCount\":0,"
							+ "\"loserRatingMilli\":1600000,\"loserMatchCount\":200}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.winner.ratingDeltaMilli").value(31_019))
				.andExpect(jsonPath("$.data.winner.kFactorMilli").value(32_000))
				.andExpect(jsonPath("$.data.winner.tierBefore").value("SILVER"))
				.andExpect(jsonPath("$.data.loser.ratingDeltaMilli").value(-15_509))
				.andExpect(jsonPath("$.data.loser.kFactorMilli").value(16_000))
				.andExpect(jsonPath("$.data.loser.tierAfter").value("PLATINUM"))
				.andExpect(jsonPath("$.data.algorithmVersion").value("elo-int-v1"));
	}

	@Test
	void looksUpExpectedScore() throws Exception {
		mockMvc.perform(get("/dev/rating/expected").param("diffPoints", "600"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.expectedPpm").value(30_653));

		mockMvc.perform(get("/dev/rating/expected").param("diffPoints", "5000"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.clampedDiffPoints").value(800))
				.andExpect(jsonPath("$.data.expectedPpm").value(9_901));
	}

	@Test
	void replaysSequenceInOrder() throws Exception {
		mockMvc.perform(post("/dev/rating/replay")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"matches\":[{\"winnerId\":\"A\",\"loserId\":\"B\"},{\"winnerId\":\"A\",\"loserId\":\"B\"}]}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.matchCount").value(2))
				// 1차: ±16000, 2차: 32점 차이(기대승률 54.59%)로 ±14530. docs/features/evaluation/api.md 11.5의 예시와 같다.
				.andExpect(jsonPath("$.data.works[0].workId").value("A"))
				.andExpect(jsonPath("$.data.works[0].ratingMilli").value(1_030_530))
				.andExpect(jsonPath("$.data.works[0].points").value(1_030))
				.andExpect(jsonPath("$.data.works[0].tier").value("SILVER"))
				.andExpect(jsonPath("$.data.works[0].wins").value(2))
				.andExpect(jsonPath("$.data.works[0].matchCount").value(2))
				.andExpect(jsonPath("$.data.works[1].workId").value("B"))
				.andExpect(jsonPath("$.data.works[1].ratingMilli").value(969_470))
				.andExpect(jsonPath("$.data.works[1].tier").value("BRONZE"))
				.andExpect(jsonPath("$.data.works[1].losses").value(2));
	}

	@Test
	void rejectsNegativeRating() throws Exception {
		mockMvc.perform(post("/dev/rating/simulate")
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"winnerRatingMilli\":-1,\"winnerMatchCount\":0,\"loserRatingMilli\":0,\"loserMatchCount\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void requiresCsrfForSimulation() throws Exception {
		mockMvc.perform(post("/dev/rating/simulate")
					.contentType(MediaType.APPLICATION_JSON)
					.content("{\"winnerRatingMilli\":1000000,\"winnerMatchCount\":0,\"loserRatingMilli\":1000000,\"loserMatchCount\":0}"))
				.andExpect(status().isForbidden());
	}
}
