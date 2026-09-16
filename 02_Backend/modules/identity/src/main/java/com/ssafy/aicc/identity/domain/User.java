package com.ssafy.aicc.identity.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

@Entity
@Table(name = "users")
public class User {

	private static final int MIN_NICKNAME_LENGTH = 2;
	private static final int MAX_NICKNAME_LENGTH = 12;
	private static final int NICKNAME_COLUMN_LENGTH = 50;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = NICKNAME_COLUMN_LENGTH)
	private String nickname;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserRole role;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private UserStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@Column(name = "wallet_address", length = 42)
	private String walletAddress;

	@Version
	@Column(nullable = false)
	private long version;

	protected User() {
	}

	private User(String nickname, Instant now) {
		this.nickname = requireNickname(nickname);
		this.role = UserRole.USER;
		this.status = UserStatus.ACTIVE;
		this.createdAt = now;
		this.updatedAt = now;
	}

	public static User create(String nickname, Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		return new User(nickname, now);
	}

	public Long getId() {
		return id;
	}

	public String getNickname() {
		return nickname;
	}

	public UserRole getRole() {
		return role;
	}

	public UserStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

	public String getWalletAddress() {
		return walletAddress;
	}

	public long getVersion() {
		return version;
	}

	public void changeNickname(String nickname, Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		this.nickname = requireNickname(nickname);
		this.updatedAt = now;
	}

	public void linkWallet(String walletAddress, Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}

		String normalized = WalletAddress.normalize(walletAddress);
		if (this.walletAddress == null) {
			this.walletAddress = normalized;
			this.updatedAt = now;
			return;
		}
		if (this.walletAddress.equals(normalized)) {
			return;
		}
		throw new IllegalStateException("wallet address is already linked");
	}

	public static String normalizeNickname(String nickname) {
		return requireNickname(nickname);
	}

	private static String requireNickname(String nickname) {
		if (nickname == null || nickname.isBlank()) {
			throw new IllegalArgumentException("nickname must not be blank");
		}

		String normalized = nickname.trim();
		if (normalized.length() < MIN_NICKNAME_LENGTH) {
			throw new IllegalArgumentException("nickname must contain at least 2 characters");
		}
		if (normalized.length() > MAX_NICKNAME_LENGTH) {
			throw new IllegalArgumentException("nickname must not exceed 12 characters");
		}
		return normalized;
	}
}
