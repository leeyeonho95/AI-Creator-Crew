package com.ssafy.aicc;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"));
	}

	@Bean
	@ServiceConnection(name = "redis")
	GenericContainer<?> redisContainer() {
		return new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
				.withExposedPorts(6379);
	}

	/**
	 * 테스트 전용 브로커. **없으면 CI 에서 컨텍스트가 통째로 죽는다.**
	 *
	 * <p>CI 는 테스트를 {@code --network host} 컨테이너에서 돌린다
	 * (06_Infra/scripts/test.sh — Testcontainers 가 호스트 데몬에 컨테이너를 만들고
	 * 테스트 JVM 이 localhost:<랜덤포트> 로 붙어야 하기 때문이다).
	 * 그 결과 {@code spring.rabbitmq.host} 의 기본값 {@code localhost:5672} 가
	 * **서버에서 실제로 돌고 있는 dev 브로커**를 가리킨다.
	 *
	 * <p>기본 자격증명 guest/guest 로 붙으려다 거부당하는데, 인증 실패는
	 * {@code FatalListenerStartupException} 이라 리스너가 재시도하지 않고
	 * {@code internalRabbitListenerEndpointRegistry} 기동이 실패한다.
	 * 그러면 ApplicationContext 가 못 뜨고 DB 를 쓰는 테스트가 전부 쓸려나간다.
	 * 2026-09-21 에 284개 중 244개가 그렇게 죽었다.
	 *
	 * <p>로컬에서는 localhost:5672 가 비어 있어 **연결 거부 → 재시도**로 끝나
	 * 컨텍스트가 뜬다. 그래서 로컬만 통과하고 CI 만 실패했다.
	 *
	 * <p>자격증명이 우연히 맞았다면 더 나빴다 — 테스트가 운영 중인
	 * {@code gpu_result_queue} 를 소비해 GPU 결과를 가로챘을 것이다.
	 *
	 * <p>@ServiceConnection 을 쓰지 않는다. redis 와 달리 RabbitMQ 의 ConnectionDetails
	 * 팩토리는 RabbitMQContainer 타입을 요구해서, GenericContainer 에 붙이면
	 * ConnectionDetailsNotFoundException 이 난다. 그 타입을 쓰려면
	 * testcontainers-rabbitmq 의존성을 더해야 하므로 속성을 직접 넣는다.
	 */
	@Bean
	GenericContainer<?> rabbitContainer() {
		return new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-alpine"))
				.withExposedPorts(5672);
	}

	/**
	 * 위 컨테이너의 실제 포트를 spring.rabbitmq.* 에 넣는다.
	 *
	 * <p>이게 없으면 기본값 localhost:5672 가 그대로 쓰이고, CI 처럼
	 * 호스트에 브로커가 있는 환경에서는 그쪽에 붙어버린다.
	 * 자격증명은 rabbitmq 이미지 기본값(guest/guest)이다.
	 */
	@Bean
	DynamicPropertyRegistrar rabbitProperties(GenericContainer<?> rabbitContainer) {
		return registry -> {
			registry.add("spring.rabbitmq.host", rabbitContainer::getHost);
			registry.add("spring.rabbitmq.port", () -> rabbitContainer.getMappedPort(5672));
			registry.add("spring.rabbitmq.username", () -> "guest");
			registry.add("spring.rabbitmq.password", () -> "guest");
		};
	}

}
