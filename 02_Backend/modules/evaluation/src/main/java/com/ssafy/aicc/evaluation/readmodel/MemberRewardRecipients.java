package com.ssafy.aicc.evaluation.readmodel;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 보상을 받을 회원의 지갑. Identity 표 대신 Evaluation 회원 읽기 모델({@code member_profiles}, V43)을 본다(MSA 4단계).
 *
 * <p>판정은 Identity 의 {@code findActiveUser} 와 같다 — 없으면 401, 활성이 아니면 403. app 단독 배포는 읽기 모델이
 * Identity 변경과 같은 트랜잭션에서 바뀌어 차이가 없다. identity-service 가 떨어져 있으면 relay 주기만큼 늦을 수 있다
 * (지갑을 막 연결한 직후의 보상은 "지갑 없음"으로 끝날 수 있다 — 결정 #24).
 */
@Component
public class MemberRewardRecipients {

	private final JdbcClient jdbc;

	MemberRewardRecipients(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/** @return 연결된 지갑. 없으면 null */
	public String walletOfActiveMember(long userId) {
		Member member = jdbc.sql("SELECT status, wallet_address FROM member_profiles WHERE user_id = :id")
				.param("id", userId)
				.query((row, index) -> new Member(row.getString("status"), row.getString("wallet_address")))
				.optional()
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
		if (!"ACTIVE".equals(member.status())) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		return member.walletAddress();
	}

	private record Member(String status, String walletAddress) {
	}
}
