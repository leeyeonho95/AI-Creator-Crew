package com.ssafy.aicc.identity.outbox;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 가입 보상 전달 감시를 주기적으로 돌려 상태가 바뀔 때 로그를 남긴다(6단계 정책 10). 가입 보상 relay 를 돌리는 실행 파일에서만
 * 켠다({@code aicc.identity.signup-reward-watch.enabled}, identity-service 기본 켜짐). 테스트 컨텍스트에서 저절로 돌지 않게 기본은
 * 꺼져 있다.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "aicc.identity.signup-reward-watch", name = "enabled", havingValue = "true")
class SignupRewardWatchScheduling {

	private final SignupRewardWatch watch;

	SignupRewardWatchScheduling(SignupRewardWatch watch) {
		this.watch = watch;
	}

	@Scheduled(fixedDelayString = "${aicc.identity.signup-reward-watch.fixed-delay:1m}",
			initialDelayString = "${aicc.identity.signup-reward-watch.fixed-delay:1m}")
	void check() {
		watch.check();
	}
}
