package com.ssafy.aicc.studio.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.ssafy.aicc.studio.application.StudioResultRetryWorker;

/**
 * 받아 둔 생성 결과의 작품 등록 재시도 주기(MSA 5단계). `aicc.studio.result-retry.enabled=false` 로 끈다.
 *
 * <p>리퍼와 같은 이유로 테스트에서는 꺼 둔다.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.studio.result-retry", name = "enabled", havingValue = "true")
class StudioResultRetrySchedulingConfiguration {

	private final StudioResultRetryWorker worker;

	StudioResultRetrySchedulingConfiguration(StudioResultRetryWorker worker) {
		this.worker = worker;
	}

	@Scheduled(fixedDelayString = "${aicc.studio.result-retry.fixed-delay:15s}")
	void retry() {
		worker.retryDue();
	}
}
