package com.ssafy.aicc.blockchain;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/** 이전 app 로컬 모드 설정이 남아 있으면 조용히 체인 기능을 끄지 않고 기동을 중단한다. */
@Configuration(proxyBeanMethods = false)
class BlockchainModeGuard {
	BlockchainModeGuard(
			@Value("${BLOCKCHAIN_ENABLED:false}") boolean legacyLocalEnabled,
			@Value("${aicc.blockchain.remote.enabled:false}") boolean remoteEnabled,
			@Value("${aicc.blockchain.work-registration.enabled:false}") boolean workRegistrationEnabled
	) {
		if (legacyLocalEnabled) {
			throw new IllegalStateException("app no longer supports BLOCKCHAIN_ENABLED=true; use BLOCKCHAIN_REMOTE_ENABLED=true");
		}
		if (workRegistrationEnabled && !remoteEnabled) {
			throw new IllegalStateException("WORK_REGISTRATION_ENABLED requires BLOCKCHAIN_REMOTE_ENABLED=true in app");
		}
	}
}
