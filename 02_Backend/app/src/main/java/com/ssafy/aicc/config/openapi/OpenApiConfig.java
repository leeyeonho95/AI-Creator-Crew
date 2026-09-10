package com.ssafy.aicc.config.openapi;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

	@Bean
	OpenAPI aiccOpenApi() {
		return new OpenAPI()
				.info(new Info()
						.title("AICC API")
						.description("AI Creator Crew Backend API")
						.version("1.0.0"));
	}

	@Bean
	GroupedOpenApi externalApi() {
		return GroupedOpenApi.builder()
				.group("external-api")
				.pathsToMatch("/api/**")
				.build();
	}

	@Bean
	GroupedOpenApi internalApi() {
		return GroupedOpenApi.builder()
				.group("internal-api")
				.pathsToMatch("/internal/**")
				.build();
	}
}
