package com.ssafy.aicc;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import com.ssafy.aicc.identity.controller.LocalAuthController;
import com.ssafy.aicc.identity.service.LocalAuthenticationService;

class LocalAuthenticationProfileTests {

	@Test
	void doesNotRegisterLocalAuthenticationComponentsInProdProfile() {
		try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
			context.getEnvironment().setActiveProfiles("prod");
			context.register(LocalAuthController.class, LocalAuthenticationService.class);
			context.refresh();

			assertThat(context.getBeansOfType(LocalAuthController.class)).isEmpty();
			assertThat(context.getBeansOfType(LocalAuthenticationService.class)).isEmpty();
		}
	}
}
