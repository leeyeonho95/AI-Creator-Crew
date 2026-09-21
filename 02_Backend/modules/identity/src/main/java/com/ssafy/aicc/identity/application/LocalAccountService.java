package com.ssafy.aicc.identity.application;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.token.IssuedTokenPair;
import com.ssafy.aicc.identity.token.JwtAuthTokenService;
import com.ssafy.aicc.identity.token.TokenSubject;

/**
 * 아이디·비밀번호 가입과 로그인.
 *
 * <p>소셜 로그인({@link ExternalLoginService})과 나란한 자리다. 토큰 발급과 응답 모양이 같아서
 * 화면은 둘을 구분하지 않는다 - 다른 것은 신원을 어디서 얻느냐뿐이다.
 */
@Service
public class LocalAccountService {

	private static final int MIN_PASSWORD_LENGTH = 8;

	/** BCrypt 는 72바이트를 넘는 입력을 조용히 자른다. 자르지 말고 거절한다. */
	private static final int MAX_PASSWORD_LENGTH = 72;

	private final LocalAccountTransaction accountTransaction;
	private final JwtAuthTokenService tokenService;

	public LocalAccountService(
			LocalAccountTransaction accountTransaction,
			JwtAuthTokenService tokenService
	) {
		this.accountTransaction = accountTransaction;
		this.tokenService = tokenService;
	}

	/**
	 * 아이디를 쓸 수 있는지.
	 *
	 * <p>규칙에 안 맞는 값도 「쓸 수 없다」로 답한다. 화면이 입력 중에 부르는 자리라
	 * 오류를 던지면 타이핑하는 내내 빨간 줄이 뜬다.
	 */
	public boolean isHandleAvailable(String handle) {
		String normalized;
		try {
			normalized = User.normalizeHandle(handle);
		} catch (IllegalArgumentException invalidHandle) {
			return false;
		}
		return accountTransaction.isHandleAvailable(normalized);
	}

	public ExternalLoginResult signup(String handle, String password, String nickname, boolean rememberMe) {
		String normalizedHandle = normalizeHandle(handle);
		String normalizedNickname = normalizeNickname(nickname);
		requirePassword(password);

		IdentityProvisioningResult identity;
		try {
			identity = accountTransaction.create(
					normalizedHandle,
					password,
					normalizedNickname,
					Instant.now()
			);
		} catch (DataIntegrityViolationException conflict) {
			// 같은 아이디·닉네임으로 동시에 들어온 경우다. 어느 쪽이 부딪혔는지 예외에서
			// 가려내기 어려우므로 아이디 쪽으로 안내한다 - 화면이 먼저 확인하는 값이다.
			throw new BusinessException(IdentityErrorCode.HANDLE_ALREADY_EXISTS);
		}
		return issue(identity, rememberMe);
	}

	public ExternalLoginResult login(String handle, String password, boolean rememberMe) {
		String normalizedHandle;
		try {
			normalizedHandle = User.normalizeHandle(handle);
		} catch (IllegalArgumentException invalidHandle) {
			// 규칙에 안 맞는 아이디는 가입될 수 없으므로 없는 것과 같다.
			throw new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS);
		}
		IdentityProvisioningResult identity =
				accountTransaction.authenticate(normalizedHandle, password, Instant.now());
		return issue(identity, rememberMe);
	}

	private ExternalLoginResult issue(IdentityProvisioningResult identity, boolean rememberMe) {
		IssuedTokenPair tokens = tokenService.issue(
				new TokenSubject(identity.userId(), identity.role(), identity.status()),
				rememberMe
		);
		return new ExternalLoginResult(identity, tokens);
	}

	private static String normalizeHandle(String handle) {
		try {
			return User.normalizeHandle(handle);
		} catch (IllegalArgumentException invalidHandle) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "사용할 수 없는 아이디입니다.");
		}
	}

	private static String normalizeNickname(String nickname) {
		try {
			return User.normalizeNickname(nickname);
		} catch (IllegalArgumentException invalidNickname) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "사용할 수 없는 닉네임입니다.");
		}
	}

	private static void requirePassword(String password) {
		if (password == null
				|| password.length() < MIN_PASSWORD_LENGTH
				|| password.length() > MAX_PASSWORD_LENGTH) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "비밀번호는 8자 이상 72자 이하여야 합니다.");
		}
	}
}
