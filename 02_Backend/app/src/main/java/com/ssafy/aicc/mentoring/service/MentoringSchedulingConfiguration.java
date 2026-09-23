package com.ssafy.aicc.mentoring.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 리퍼를 주기적으로 돌린다.
 *
 * <p><b>등록을 리퍼 자신이 하지 않는다.</b> 테스트에서 저절로 돌면 남의 행을 건드린다
 * ({@code StudioSchedulingConfiguration} 과 같은 이유).
 *
 * <p>주기가 짧을 이유는 없다. 기한은 72시간이고 지급 재시도도 급하지 않다 — 1분이면
 * 사용자가 알아채기 전에 정리된다.
 */
@Configuration
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
public class MentoringSchedulingConfiguration {

	private final MentoringReaper reaper;

	MentoringSchedulingConfiguration(MentoringReaper reaper) {
		this.reaper = reaper;
	}

	@Scheduled(fixedDelayString = "${aicc.mentoring.reaper.fixed-delay:60s}")
	void reap() {
		reaper.reap();
	}
}
