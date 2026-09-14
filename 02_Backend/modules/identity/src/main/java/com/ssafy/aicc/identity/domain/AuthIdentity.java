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
@Table(name = "auth_identities")
public class AuthIdentity {

	private static final int MAX_PROVIDER_USER_ID_LENGTH = 255;
	private static final int MAX_EMAIL_LENGTH = 255;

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
