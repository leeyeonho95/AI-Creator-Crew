package com.ssafy.aicc.admin.adapter;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.admin.service.IdentitySanctions;
import com.ssafy.aicc.identity.application.SanctionService;
import com.ssafy.aicc.identity.domain.UserSanctionStatus;

/** 같은 프로세스(app 단독)의 제재 명령 — Identity 모듈 서비스를 바로 부른다 */
@Component
@ConditionalOnProperty(prefix = "aicc.identity.sanctions.remote", name = "enabled", havingValue = "false",
		matchIfMissing = true)
class LocalIdentitySanctions implements IdentitySanctions {

	private final SanctionService sanctions;

	LocalIdentitySanctions(SanctionService sanctions) {
		this.sanctions = sanctions;
	}

	@Override
	public void apply(long userId, UserSanctionStatus status, String note, long adminId) {
		sanctions.apply(userId, status, note, adminId);
	}
}
