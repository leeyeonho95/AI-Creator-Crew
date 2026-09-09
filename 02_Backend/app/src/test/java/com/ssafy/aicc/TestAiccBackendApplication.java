package com.ssafy.aicc;

import org.springframework.boot.SpringApplication;

public class TestAiccBackendApplication {

	public static void main(String[] args) {
		SpringApplication.from(AiccBackendApplication::main)
				.with(TestcontainersConfiguration.class)
				.run(args);
	}

}
