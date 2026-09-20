package com.ssafy.aicc.studio.queue;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * GPU 작업 큐 수치. `aicc.studio.queue.*`로 바인딩한다.
 *
 * <p>큐 이름은 `05_ML/config.py`의 `JOB_QUEUE`와 같아야 한다. 큐의 소유자는 EC2이고
 * 워커는 선언하지 않으므로(`DECLARE_QUEUES=0`), Spring도 **선언하지 않고 발행만 한다**.
 * 이미 있는 큐를 인자가 다른 채로 재선언하면 406 PRECONDITION_FAILED가 나고
 * 워커의 재접속 루프가 영원히 돈다.
 */
@ConfigurationProperties("aicc.studio.queue")
public record GpuQueueProperties(String jobQueue, String resultQueue, Duration probeTimeout) {

	public GpuQueueProperties {
		if (jobQueue == null || jobQueue.isBlank()) {
			throw new IllegalArgumentException("jobQueue must not be blank");
		}
		if (resultQueue == null || resultQueue.isBlank()) {
			throw new IllegalArgumentException("resultQueue must not be blank");
		}
		if (probeTimeout == null || probeTimeout.isNegative() || probeTimeout.isZero()) {
			throw new IllegalArgumentException("probeTimeout must be positive");
		}
	}
}
