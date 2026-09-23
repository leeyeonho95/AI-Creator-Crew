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
@Table(name = "users", schema = "identity")
public class User {

	private static final int MIN_NICKNAME_LENGTH = 2;
	private static final int MAX_NICKNAME_LENGTH = 12;
	private static final int NICKNAME_COLUMN_LENGTH = 50;
	private static final int HANDLE_COLUMN_LENGTH = 20;
	/** 프론트 SignupPage 의 zod 규칙이 3자다. 서버가 더 빡빡하면 화면만 통과하고 가입에서 막힌다. */
	private static final int MIN_HANDLE_LENGTH = 3;
	private static final int MAX_HANDLE_LENGTH = 20;

	/** URL 에 그대로 들어가므로({@code /u/:handle}) 안전한 문자만 받는다. */
	private static final java.util.regex.Pattern HANDLE_PATTERN =
			java.util.regex.Pattern.compile("^[a-z0-9_-]+$");

	/**
	 * 쓸 수 없는 아이디.
	 *
	 * <ul>
	 *   <li>{@code local-developer} - local 프로필 개발 로그인이 쓰는 값이다.
	 *   <li>{@code u} + 숫자 - V17 백필과 {@link #defaultHandle} 이 만드는 꼴이다.
	 *       누가 {@code u1} 로 가입하면 id 가 1인 사용자와 부딪혀 한쪽이 가입에 실패한다.
	 * </ul>
	 */
	private static final java.util.Set<String> RESERVED_HANDLES = java.util.Set.of("local-developer");
	private static final java.util.regex.Pattern RESERVED_HANDLE_PATTERN =
			java.util.regex.Pattern.compile("^u[0-9]+$");

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = NICKNAME_COLUMN_LENGTH)
	private String nickname;

	/**
	 * 로그인 아이디이면서 공개 프로필 주소(`/u/:handle`)다.
	 *
	 * <p>V17 이전 사용자는 {@code "u" + id} 로 백필됐다. nullable 인 이유는 그 백필을
	 * 거치지 않은 행이 생길 수 있어서이고, 값을 넣는 쪽은 아직 없다 - 가입 흐름에서 채운다.
	 *
	 * <p>유일성은 {@code lower(handle)} 기준이다(uk_users_handle). 대소문자만 다른 아이디는
	 * 같은 것으로 본다.
	 */
	@Column(length = HANDLE_COLUMN_LENGTH)
	private String handle;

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

	/**
	 * 자체 가입. 사용자가 고른 아이디를 그대로 쓴다.
	 *
	 * <p>OAuth 가입과 달리 id 를 기다리지 않는다 - handle 이 이미 있으므로
	 * {@link #assignDefaultHandle} 은 아무것도 하지 않는다.
	 */
	public static User create(String nickname, String handle, Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		User user = new User(nickname, now);
		user.handle = requireHandle(handle);
		return user;
	}

	public Long getId() {
		return id;
	}

	public String getNickname() {
		return nickname;
	}

	public String getHandle() {
		return handle;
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

	/**
	 * 어뷰징 제재로 계정을 정지한다(SC-31).
	 *
	 * <p><b>ACTIVE 만 정지한다.</b> 탈퇴한 계정을 정지로 바꾸면 떠난 사람을 다시 끌어오는 셈이고,
	 * 이미 정지면 시각만 흔들 이유가 없다.
	 */
	public void suspend(Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		if (this.status != UserStatus.ACTIVE) {
			return;
		}
		this.status = UserStatus.SUSPENDED;
		this.updatedAt = now;
	}

	/**
	 * 정지를 푼다.
	 *
	 * <p><b>SUSPENDED 만 되돌린다.</b> 탈퇴(WITHDRAWN)를 ACTIVE 로 바꾸면 관리자가 떠난 계정을
	 * 되살리게 된다 - 제재 해제는 정지를 푸는 일이지 가입 상태를 만드는 일이 아니다.
	 */
	public void restoreActive(Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		if (this.status != UserStatus.SUSPENDED) {
			return;
		}
		this.status = UserStatus.ACTIVE;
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

	/**
	 * 저장 직후 기본 handle 을 채운다.
	 *
	 * <p>OAuth 가입에는 사용자가 고른 아이디가 없다. 그래도 공개 프로필 주소(`/u/:handle`)는
	 * 있어야 하므로 V17 백필과 같은 규칙으로 만든다. {@code "u" + id} 라 <b>save 로 id 를
	 * 받은 다음</b> 불러야 한다.
	 *
	 * <p>이미 값이 있으면 아무것도 하지 않는다 - 자체 가입은 사용자가 고른 아이디를 먼저 넣는다.
	 */
	public void assignDefaultHandle(Instant now) {
		if (now == null) {
			throw new IllegalArgumentException("now must not be null");
		}
		if (this.handle != null) {
			return;
		}
		if (this.id == null) {
			throw new IllegalStateException("id must be assigned before the default handle");
		}
		this.handle = defaultHandle(this.id);
		this.updatedAt = now;
	}

	/**
	 * handle 이 비어 있으면 기본값으로 대신한다.
	 *
	 * <p>V17 백필을 거치지 않은 행이 남아 있어도 공개 프로필 주소가 비지 않게 한다.
	 * 백필과 같은 값이라 화면에서는 차이가 없다.
	 *
	 * <p><b>아직 저장되지 않은 엔티티는 null 을 준다.</b> id 가 없으면 기본값을 만들 수 없다.
	 * 조회 경로는 늘 {@code findById} 로 가져온 엔티티라 실제로는 일어나지 않지만,
	 * 읽기 메서드가 예외를 던지면 곤란하므로 조용히 비운다.
	 */
	public String handleOrDefault() {
		if (handle != null) {
			return handle;
		}
		return id != null ? defaultHandle(id) : null;
	}

	/** V17 백필과 같은 규칙. 엔티티를 거치지 않는 JDBC 조회에서도 같은 값을 쓰려고 열어둔다. */
	public static String defaultHandle(long userId) {
		return "u" + userId;
	}

	public static String normalizeNickname(String nickname) {
		return requireNickname(nickname);
	}

	/**
	 * 아이디를 소문자로 맞추고 규칙을 확인한다.
	 *
	 * <p>유일성이 {@code lower(handle)} 기준이라 저장도 소문자로 통일한다. 그래야 화면에 보이는
	 * 값과 주소가 갈리지 않는다 - {@code /u/Admin} 과 {@code /u/admin} 이 같은 사람인데
	 * 링크가 두 벌이 되면 곤란하다.
	 */
	public static String normalizeHandle(String handle) {
		return requireHandle(handle);
	}

	private static String requireHandle(String handle) {
		if (handle == null || handle.isBlank()) {
			throw new IllegalArgumentException("handle must not be blank");
		}

		String normalized = handle.trim().toLowerCase(java.util.Locale.ROOT);
		if (normalized.length() < MIN_HANDLE_LENGTH) {
			throw new IllegalArgumentException("handle must contain at least 3 characters");
		}
		if (normalized.length() > MAX_HANDLE_LENGTH) {
			throw new IllegalArgumentException("handle must not exceed 20 characters");
		}
		if (!HANDLE_PATTERN.matcher(normalized).matches()) {
			throw new IllegalArgumentException("handle may contain only a-z, 0-9, _ and -");
		}
		if (RESERVED_HANDLES.contains(normalized) || RESERVED_HANDLE_PATTERN.matcher(normalized).matches()) {
			throw new IllegalArgumentException("handle is reserved");
		}
		return normalized;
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
