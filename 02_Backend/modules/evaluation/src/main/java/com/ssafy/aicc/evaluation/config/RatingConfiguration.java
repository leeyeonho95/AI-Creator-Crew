package com.ssafy.aicc.evaluation.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ssafy.aicc.evaluation.rating.EloParameters;
import com.ssafy.aicc.evaluation.rating.ExpectedScoreTable;
import com.ssafy.aicc.evaluation.rating.IntegerEloCalculator;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;

/**
 * Rating 계산기 빈. 애플리케이션 기동 시 커밋된 룩업테이블을 읽고 해시를 검증하므로,
 * 테이블이 손상되면 기동 단계에서 실패한다.
 */
@Configuration(proxyBeanMethods = false)
public class RatingConfiguration {

	@Bean
	EloParameters eloParameters() {
		return EloParameters.V1;
	}

	@Bean
	ExpectedScoreTable expectedScoreTable(EloParameters parameters) {
		return ExpectedScoreTable.load(ExpectedScoreTable.V1_RESOURCE, parameters.maxDiffPoints());
	}

	@Bean
	RatingCalculator ratingCalculator(EloParameters parameters, ExpectedScoreTable table) {
		return new IntegerEloCalculator(parameters, table);
	}
}
