package com.ssafy.aicc.evaluation.dev;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

class LocalPlaySessionTestProfileTests {

	@Test
	void doesNotRegisterPlaySessionTestControllerInProdProfile() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.getEnvironment().setActiveProfiles("prod");
			context.register(LocalPlaySessionTestController.class);
			context.refresh();

			assertThat(context.getBeansOfType(LocalPlaySessionTestController.class)).isEmpty();
		}
	}
}
