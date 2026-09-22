package com.ssafy.aicc.studio.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.ssafy.aicc.studio.application.StudioJobReaper;
import com.ssafy.aicc.studio.application.StudioSettleConfirmer;

/**
 * 리퍼 주기 등록. 기본은 켜져 있고 `aicc.studio.reaper.enabled=false` 로 끈다.
 *
 * <p>스케줄을 리퍼 클래스가 아니라 app에서 붙인다. 테스트 컨텍스트에서 저절로 돌면
 * 다른 테스트가 만든 잡을 EXPIRED로 바꿔 버린다.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.studio.reaper", name = "enabled", havingValue = "true")
class StudioSchedulingConfiguration {

	private final StudioJobReaper reaper;
	private final StudioSettleConfirmer confirmer;

	StudioSchedulingConfiguration(StudioJobReaper reaper, StudioSettleConfirmer confirmer) {
		this.reaper = reaper;
		this.confirmer = confirmer;
	}

	/**
	 * 데드라인이 90초이므로 그보다 훨씬 촘촘해야 한다. 홀드가 풀리기까지 사용자가 기다리는
	 * 시간이 이 주기만큼 늘어난다.
	 */
	@Scheduled(fixedDelayString = "${aicc.studio.reaper.fixed-delay:15s}")
	void reap() {
		reaper.reap();
	}

	/**
	 * PENDING 으로 남은 정산을 마무리한다.
	 *
	 * <p>리퍼보다 느려도 된다. 사용자는 이미 낙관적으로 넘어갔고, 늦어서 손해 보는 것은
	 * 가용 잔액이 잠깐 덜 보이는 것뿐이다. 대신 <b>리퍼의 홀드 만료(30분)보다는 훨씬
	 * 빨라야 한다</b> — 확정 전에 홀드가 풀리면 태운 토큰이 공짜가 된다.
	 */
	@Scheduled(fixedDelayString = "${aicc.studio.settle.fixed-delay:30s}")
	void confirmSettlements() {
		confirmer.confirm();
	}
}
