package com.ssafy.aicc.identity.application;

import org.springframework.jdbc.core.simple.JdbcClient;

import com.ssafy.aicc.common.security.AccountStatusGate;

/**
 * 계정 상태를 Identity 정본({@code identity.users.status})에서 바로 본다(6단계 정책 3). Identity 서비스 자신과 app 단독 모드가 쓴다.
 * 다른 서비스와 MSA 스택의 app 은 {@code RemoteAccountStatusGate} 로 Identity 내부 API 에 묻는다.
 *
 * <p>빈으로 등록하지 않는다 — 어느 확인기를 쓸지는 각 보안 설정이 정한다(모듈이 app 에도 실린다).
 */
public class IdentityAccountStatusGate implements AccountStatusGate {

	private final JdbcClient jdbc;

	public IdentityAccountStatusGate(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public boolean isActive(long userId) {
		try {
			return jdbc.sql("SELECT status FROM identity.users WHERE id = :id")
					.param("id", userId)
					.query(String.class)
					.optional()
					.map("ACTIVE"::equals)
					.orElse(false);
		} catch (RuntimeException failure) {
			throw new AccountStatusUnavailableException("identity database is unavailable", failure);
		}
	}
}
