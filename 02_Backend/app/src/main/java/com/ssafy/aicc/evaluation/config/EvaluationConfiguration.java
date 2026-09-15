package com.ssafy.aicc.evaluation.config;

import java.security.SecureRandom;
import java.util.Random;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ssafy.aicc.evaluation.pairing.PairDrawPolicy;
import com.ssafy.aicc.evaluation.pairing.PairDrawer;
import com.ssafy.aicc.evaluation.session.PlaySessionProperties;

/**
 * 평가 모듈의 설정 바인딩과 공용 빈. 난수는 빈으로 두어 테스트에서 고정값으로 바꿀 수 있게 한다.
 * 시각은 identity 모듈의 {@code Clock} 빈(UTC)을 타입으로 주입받아 재사용한다. 두 번째 Clock 빈을 두면
 * 기존 구성요소의 타입 주입이 깨진다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PlaySessionProperties.class)
public class EvaluationConfiguration {

	@Bean
	Random pairDrawRandom() {
		return new SecureRandom();
	}

	@Bean
	PairDrawPolicy pairDrawPolicy(PlaySessionProperties properties) {
		return properties.toDrawPolicy();
	}

	@Bean
	PairDrawer pairDrawer(PairDrawPolicy policy, Random pairDrawRandom) {
		return new PairDrawer(policy, pairDrawRandom);
	}
}
