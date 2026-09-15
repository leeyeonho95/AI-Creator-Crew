package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import com.ssafy.aicc.evaluation.pairing.PairDrawer;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;
import com.ssafy.aicc.evaluation.session.PlaySessionProperties;

/**
 * 평가 설정 기본값(D15 임시값)이 application.yml에서 바인딩되고 공용 빈이 등록되는지 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class EvaluationConfigurationTests {

	@Autowired
	private PlaySessionProperties properties;

	@Autowired
	private PairDrawer pairDrawer;

	@Autowired
	private RatingCalculator ratingCalculator;

	@Test
	void bindsPlaySessionDefaults() {
		assertThat(properties.sessionTtl()).isEqualTo(Duration.ofHours(6));
		assertThat(properties.completedTtl()).isEqualTo(Duration.ofMinutes(10));
		assertThat(properties.maxPrefetch()).isEqualTo(3);
		assertThat(properties.minCandidates()).isEqualTo(8);
		assertThat(properties.weightOffset()).isEqualTo(10);
		assertThat(properties.recentWindow()).isEqualTo(Duration.ofDays(30));
		assertThat(properties.topFraction()).isEqualTo(0.3d);
		assertThat(properties.nearGapPoints()).isEqualTo(150);
		assertThat(properties.farGapPoints()).isEqualTo(400);
		assertThat(properties.goldMinMatches()).isEqualTo(20L);
	}

	@Test
	void registersDrawerWithPolicyFromProperties() {
		assertThat(pairDrawer.policy()).isEqualTo(properties.toDrawPolicy());
		assertThat(ratingCalculator.algorithmVersion()).isEqualTo("elo-int-v1");
	}
}
