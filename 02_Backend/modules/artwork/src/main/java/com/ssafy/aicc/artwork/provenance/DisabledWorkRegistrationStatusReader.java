package com.ssafy.aicc.artwork.provenance;

import java.util.Optional;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Blockchain Service 연결을 끈 개발 환경에서는 등록 요청이 없다. */
@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled", havingValue = "false", matchIfMissing = true)
class DisabledWorkRegistrationStatusReader implements WorkRegistrationStatusReader {

	@Override
	public Optional<RegistrationView> find(long artworkId) {
		return Optional.empty();
	}
}
