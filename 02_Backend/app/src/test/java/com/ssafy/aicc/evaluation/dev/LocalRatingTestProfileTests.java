package com.ssafy.aicc.evaluation.dev;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class LocalRatingTestProfileTests {

	@Test
	void doesNotRegisterRatingTestControllerInProdProfile() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.getEnvironment().setActiveProfiles("prod");
			context.register(LocalRatingTestController.class);
			context.refresh();

			assertThat(context.getBeansOfType(LocalRatingTestController.class)).isEmpty();
		}
	}
}
