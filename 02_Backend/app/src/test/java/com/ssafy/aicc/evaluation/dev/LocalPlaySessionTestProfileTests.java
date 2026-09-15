package com.ssafy.aicc.evaluation.dev;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class LocalPlaySessionTestProfileTests {

	@Test
	void doesNotRegisterPlaySessionTestComponentsInProdProfile() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.getEnvironment().setActiveProfiles("prod");
			context.register(LocalPlaySessionTestController.class, FakePairCandidateSource.class);
			context.refresh();

			assertThat(context.getBeansOfType(LocalPlaySessionTestController.class)).isEmpty();
			assertThat(context.getBeansOfType(FakePairCandidateSource.class)).isEmpty();
		}
	}
}
