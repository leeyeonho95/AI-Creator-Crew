package com.ssafy.aicc.identity.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "auth_identities", schema = "identity")
public class AuthIdentity {

	private static final int MAX_PROVIDER_USER_ID_LENGTH = 255;
	private static final int MAX_EMAIL_LENGTH = 255;
	private static final int MAX_PASSWORD_HASH_LENGTH = 100;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private AuthProvider provider;

	@Column(name = "provider_user_id", nullable = false, length = MAX_PROVIDER_USER_ID_LENGTH)
	private String providerUserId;

	@Column(name = "provider_email", length = MAX_EMAIL_LENGTH)
	private String providerEmail;

	/**
	 * 자체 가입(provider = LOCAL)의 비밀번호 해시. <b>OAuth 행은 null 이다.</b>
	 *
	 * <p>별도 테이블로 빼지 않은 이유는 {@code auth_identities} 가 없는 사용자가 생기면
	 * 이 연관이 {@code optional = false} 라 깨지기 때문이다.
	 *
	 * <p>값을 넣고 확인하는 쪽은 아직 없다 - 가입·로그인 흐름에서 붙인다.
	 */
	@Column(name = "password_hash", length = MAX_PASSWORD_HASH_LENGTH)
	private String passwordHash;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected AuthIdentity() {
	}

	private AuthIdentity(
			User user,
			AuthProvider provider,
			String providerUserId,
			String providerEmail,
			Instant now
	) {
		this.user = requireUser(user);
		this.provider = requireProvider(provider);
		this.providerUserId = requireProviderUserId(providerUserId);
		this.providerEmail = normalizeEmail(providerEmail);
		this.lastLoginAt = requireNow(now);
		this.createdAt = now;
		this.updatedAt = now;
	}

	public static AuthIdentity create(
			User user,
			AuthProvider provider,
			String providerUserId,
			String providerEmail,
			Instant now
	) {
		return new AuthIdentity(user, provider, providerUserId, providerEmail, now);
	}

	/**
	 * 자체 가입(provider = LOCAL).
	 *
	 * <p>{@code providerUserId} 에 handle 을 넣는다. {@code (provider, provider_user_id)} 가
	 * unique 라 아이디 중복이 DB 에서도 막히고, local 프로필 개발 계정
	 * ({@code local-developer})과도 부딪히지 않는다.
	 *
	 * <p>이메일은 받지 않는다 - 자체 가입에 이메일 확인 절차가 없다.
	 */
	public static AuthIdentity createLocal(User user, String handle, String passwordHash, Instant now) {
		AuthIdentity identity = new AuthIdentity(user, AuthProvider.LOCAL, handle, null, now);
		identity.passwordHash = requirePasswordHash(passwordHash);
		return identity;
	}

	private static String requirePasswordHash(String passwordHash) {
		if (passwordHash == null || passwordHash.isBlank()) {
			throw new IllegalArgumentException("passwordHash must not be blank");
		}
		if (passwordHash.length() > MAX_PASSWORD_HASH_LENGTH) {
			throw new IllegalArgumentException("passwordHash must not exceed 100 characters");
		}
		return passwordHash;
	}

	public void recordSuccessfulLogin(String providerEmail, Instant now) {
		String normalizedEmail = normalizeEmail(providerEmail);
		if (normalizedEmail != null) {
			this.providerEmail = normalizedEmail;
		}
		this.lastLoginAt = requireNow(now);
		this.updatedAt = now;
	}

	public Long getId() {
		return id;
	}

	public User getUser() {
		return user;
	}

	public AuthProvider getProvider() {
		return provider;
	}

	public String getProviderUserId() {
		return providerUserId;
	}

	public String getProviderEmail() {
		return providerEmail;
	}

	public String getPasswordHash() {
		return passwordHash;
	}

	public Instant getLastLoginAt() {
		return lastLoginAt;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	private static User requireUser(User user) {
		if (user == null) {
			throw new IllegalArgumentException("user must not be null");
		}
		return user;
	}

	private static AuthProvider requireProvider(AuthProvider provider) {
		if (provider == null) {
			throw new IllegalArgumentException("provider must not be null");
		}
		return provider;
	}

	private static String requireProviderUserId(String providerUserId) {
		if (providerUserId == null || providerUserId.isBlank()) {
			throw new IllegalArgumentException("providerUserId must not be blank");
		}

		String normalized = providerUserId.trim();
		if (normalized.length() > MAX_PROVIDER_USER_ID_LENGTH) {
			throw new IllegalArgumentException("providerUserId must not exceed 255 characters");
		}
		return normalized;
	}

	private static String normalizeEmail(String providerEmail) {
		if (providerEmail == null || providerEmail.isBlank()) {
			return null;
		}

		String normalized = providerEmail.trim();
		if (normalized.length() > MAX_EMAIL_LENGTH) {
			throw new IllegalArgumentException("providerEmail must not exceed 255 characters");
		}
		return normalized;
	}

	private static Instant requireNow(Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		return now;
	}
}
