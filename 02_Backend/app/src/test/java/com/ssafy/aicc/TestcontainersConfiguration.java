package com.ssafy.aicc;

import java.time.Duration;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 테스트용 postgres · redis · rabbitmq 를 **JVM 당 한 벌만** 띄운다.
 *
 * <h2>왜 static 인가</h2>
 * 컨테이너를 {@code @Bean} 으로 두면 이 클래스가 **ApplicationContext 마다 새로 인스턴스화**되고
 * 그때마다 컨테이너 세 개가 새로 뜬다. 스프링 테스트 컨텍스트 캐시는 키가 다르면 컨텍스트를
 * 따로 만드는데, 이 모듈에는 키가 12가지 있다 —
 * {@code @AutoConfigureMockMvc} 유무, {@code properties = ...}, {@code @MockitoBean} 조합이
 * 전부 키의 일부다. 그래서 <b>컨테이너가 36개</b> 떴다.
 *
 * <p>게다가 컨텍스트는 캐시되므로 JVM 이 끝날 때까지 하나도 안 내려간다.
 * 36개가 동시에 살아 있고, 기동만으로 테스트 시간의 대부분을 쓴다.
 * 2026-09-21 측정: 284건에 <b>9분 39초</b>.
 *
 * <p>static 필드로 올리고 클래스 초기화 때 한 번만 기동하면 컨텍스트가 몇 개든 3개로 끝난다.
 *
 * <h2>왜 @Bean · @ServiceConnection 을 안 쓰나</h2>
 * 스프링 부트의 {@code TestcontainersLifecycleBeanPostProcessor} 는 컨텍스트가 닫힐 때
 * 컨테이너 빈을 {@code close()} 한다. 공유 컨테이너를 빈으로 등록하면 컨텍스트 하나가 닫히는
 * 순간 나머지 컨텍스트의 DB 까지 같이 사라진다. 지금은 컨텍스트 12개가 캐시 한도(32) 안이라
 * 아무것도 안 닫히지만, 키가 늘어 한도를 넘으면 그때부터 원인 모를 실패가 난다.
 * 빈으로 등록하지 않으면 스프링이 생명주기를 건드리지 않는다. 정리는 Ryuk 과 JVM 종료가 한다.
 *
 * <p>대신 주소를 <b>시스템 프로퍼티</b>로 넣는다. {@code DynamicPropertyRegistrar} 는
 * 스프링 테스트 컨텍스트 안에서만 동작해서 {@link TestAiccBackendApplication} 의
 * {@code main} 경로에는 적용되지 않는다. 시스템 프로퍼티는 양쪽 다 통한다.
 * {@code @SpringBootTest(properties = ...)} 는 우선순위가 더 높아 여전히 덮어쓸 수 있다.
 *
 * <h2>주의 — DB 가 공유된다</h2>
 * 전에는 컨텍스트마다 빈 DB 였지만 이제 모든 테스트가 같은 DB 를 쓴다.
 * {@code @Transactional} 이 없는 테스트 클래스는 자기가 만든 행을 스스로 치워야 한다.
 * (컨텍스트를 공유하는 클래스끼리는 원래도 DB 를 공유했으므로 범위만 넓어진 것이다.)
 */
@TestConfiguration(proxyBeanMethods = false)
@SuppressWarnings("rawtypes")
class TestcontainersConfiguration {

	/**
	 * 기동 대기 한도와 재시도.
	 *
	 * <p><b>하나가 늦게 뜨면 시험 전체가 쓸려 나간다.</b> 이 세 컨테이너는 static 블록에서
	 * 뜨므로, 하나라도 실패하면 {@code ExceptionInInitializerError} 가 되고 이 설정을 쓰는
	 * 모든 컨텍스트가 못 뜬다. 2026-09-23 CI 빌드 #170 에서 <b>499개 중 459개</b>가 그렇게
	 * 죽었다 — 원인은 {@code HostPortWaitStrategy} 타임아웃 하나였다.
	 *
	 * <p>기본값은 60초다. 이 서버는 dev·prod 스택과 Jenkins 가 같이 도는 기계라, 배포
	 * 직후처럼 디스크가 바쁠 때 그 안에 다 못 뜬다. 넉넉히 준다 — <b>늦게 뜨는 것은
	 * 기다리면 되지만 못 뜬 것은 되돌릴 수 없다.</b>
	 */
	private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(3);

	/** 한 번 어긋났다고 459개를 버리지 않는다. 두 번째는 대개 뜬다. */
	private static final int STARTUP_ATTEMPTS = 2;

	private static final PostgreSQLContainer POSTGRES =
			new PostgreSQLContainer(DockerImageName.parse("postgres:17-alpine"))
					.withStartupAttempts(STARTUP_ATTEMPTS);

	private static final GenericContainer<?> REDIS =
			new GenericContainer<>(DockerImageName.parse("redis:8-alpine"))
					.withExposedPorts(6379)
					// 기본 전략과 같되 한도만 늘린다. 다른 전략으로 바꾸면 이미지가 바뀔 때 같이 깨진다
					.waitingFor(Wait.forListeningPort().withStartupTimeout(STARTUP_TIMEOUT))
					.withStartupAttempts(STARTUP_ATTEMPTS);

	/**
	 * 테스트 전용 브로커. **없으면 CI 에서 컨텍스트가 통째로 죽는다.**
	 *
	 * <p>CI 는 테스트를 {@code --network host} 컨테이너에서 돌린다
	 * (06_Infra/scripts/test.sh — Testcontainers 가 호스트 데몬에 컨테이너를 만들고
	 * 테스트 JVM 이 localhost:&lt;랜덤포트&gt; 로 붙어야 하기 때문이다).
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
	 */
	private static final GenericContainer<?> RABBITMQ =
			new GenericContainer<>(DockerImageName.parse("rabbitmq:3.13-alpine"))
					.withExposedPorts(5672)
					.waitingFor(Wait.forListeningPort().withStartupTimeout(STARTUP_TIMEOUT))
					.withStartupAttempts(STARTUP_ATTEMPTS);

	static {
		// 셋을 동시에 올린다. 순차로 올리면 기동 시간이 그대로 더해진다.
		Startables.deepStart(POSTGRES, REDIS, RABBITMQ).join();

		System.setProperty("spring.datasource.url", jdbcUrl());
		System.setProperty("spring.datasource.username", POSTGRES.getUsername());
		System.setProperty("spring.datasource.password", POSTGRES.getPassword());
		System.setProperty("spring.datasource.driver-class-name", POSTGRES.getDriverClassName());

		System.setProperty("spring.data.redis.host", REDIS.getHost());
		System.setProperty("spring.data.redis.port", String.valueOf(REDIS.getMappedPort(6379)));

		// rabbitmq 이미지 기본 자격증명이다.
		System.setProperty("spring.rabbitmq.host", RABBITMQ.getHost());
		System.setProperty("spring.rabbitmq.port", String.valueOf(RABBITMQ.getMappedPort(5672)));
		System.setProperty("spring.rabbitmq.username", "guest");
		System.setProperty("spring.rabbitmq.password", "guest");
	}

	/**
	 * 같은 값을 테스트 환경에도 직접 넣는다.
	 *
	 * <p>값 자체는 위 시스템 프로퍼티와 같아서 없어도 되는 것처럼 보이지만,
	 * <b>이 빈이 있어야 static 블록이 제때 돈다.</b> {@code @Bean} 이 하나도 없으면
	 * 이 설정 클래스는 {@code preInstantiateSingletons} 단계에서야 인스턴스화되고,
	 * 그 순서는 DataSource 보다 뒤일 수 있다. 그러면 컨테이너가 뜨기도 전에
	 * DataSource 가 만들어진다.
	 *
	 * <p>{@code DynamicPropertyRegistrar} 빈은 {@code DynamicPropertyRegistrarBeanInitializer}
	 * (BeanFactoryInitializer)가 싱글턴 생성 **이전에** 꺼내 간다. 그 과정에서 이 메서드를
	 * 부르려면 설정 클래스를 먼저 인스턴스화해야 하고, 그때 static 블록이 돈다.
	 */
	/**
	 * app 과 같이 Identity·Artwork·Evaluation·Studio schema 를 경로에 둔다(application-local·prod 의 currentSchema, V36·V38·V42·V44).
	 */
	static String jdbcUrl() {
		String url = POSTGRES.getJdbcUrl();
		return url + (url.contains("?") ? "&" : "?") + "currentSchema=public,identity,artwork,evaluation,studio,mentoring";
	}

	@Bean
	DynamicPropertyRegistrar testcontainerProperties() {
		return registry -> {
			registry.add("spring.datasource.url", TestcontainersConfiguration::jdbcUrl);
			registry.add("spring.datasource.username", POSTGRES::getUsername);
			registry.add("spring.datasource.password", POSTGRES::getPassword);
			registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
			registry.add("spring.data.redis.host", REDIS::getHost);
			registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
			registry.add("spring.rabbitmq.host", RABBITMQ::getHost);
			registry.add("spring.rabbitmq.port", () -> RABBITMQ.getMappedPort(5672));
			registry.add("spring.rabbitmq.username", () -> "guest");
			registry.add("spring.rabbitmq.password", () -> "guest");
		};
	}

	/**
	 * GPU 큐를 테스트 브로커에 만들어 둔다. **이게 없으면 클래스마다 15초를 버린다.**
	 *
	 * <p>{@code StudioResultListener} 는 결과 큐를 passive 로 선언한다 — 없으면 만들지 않고
	 * 실패한다. 실패하면 {@code BlockingQueueConsumer} 가
	 * {@code declarationRetries}(기본 3) × {@code failedDeclarationRetryInterval}(기본 5초)
	 * 동안 다시 시도하고, 그동안 {@code SimpleMessageListenerContainer.doStart()} 의
	 * {@code waitForConsumersToStart} 가 <b>테스트 스레드를 붙잡고 있다.</b>
	 * 2026-09-21 측정에서 테스트 클래스 하나당 정확히 15.5초씩 나갔다.
	 * {@code missing-queues-fatal: false} 라 실패해도 죽지는 않아서, 느리기만 하고 안 보인다.
	 *
	 * <p>운영에서는 EC2 가 큐의 소유자이고 애플리케이션은 선언하지 않는다
	 * (application.yml 의 job-queue 주석). 그 규칙은 그대로 두고, 임시 브로커에는
	 * 여기서 만들어 준다 — 서버에서 EC2 가 해주는 일을 테스트에서는 이쪽이 대신하는 것이다.
	 */
	@Bean
	Queue gpuJobQueue(@Value("${aicc.studio.queue.job-queue}") String name) {
		return QueueBuilder.durable(name).build();
	}

	@Bean
	Queue gpuResultQueue(@Value("${aicc.studio.queue.result-queue}") String name) {
		return QueueBuilder.durable(name).build();
	}

}
