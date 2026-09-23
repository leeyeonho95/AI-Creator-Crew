package com.ssafy.aicc.studio.config;

import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.ssafy.aicc.studio.queue.GpuQueueProperties;

/**
 * 스튜디오 모듈 배선. 큐는 여기서 **선언하지 않는다** — {@code Queue} 빈을 두면
 * 자동 구성된 {@code RabbitAdmin}이 기동 때 선언을 시도하고, 인자가 다른 채로 재선언되면
 * 406 PRECONDITION_FAILED가 난다. 큐의 소유자는 EC2다.
 */
@Configuration
@EnableConfigurationProperties(GpuQueueProperties.class)
class StudioConfiguration {

	/**
	 * 프로브 전용 템플릿. 자동 구성된 공용 {@code RabbitTemplate}의 응답 대기 시간을
	 * 건드리지 않으려고 따로 둔다. 기본값 5초는 8.6초가 걸리는 생성 작업에 짧고,
	 * 반대로 살아 있는지 보는 데는 길다.
	 */
	@Bean
	RabbitTemplate gpuProbeRabbitTemplate(ConnectionFactory connectionFactory, GpuQueueProperties properties) {
		RabbitTemplate template = new RabbitTemplate(connectionFactory);
		template.setReplyTimeout(properties.probeTimeout().toMillis());
		return template;
	}
}
