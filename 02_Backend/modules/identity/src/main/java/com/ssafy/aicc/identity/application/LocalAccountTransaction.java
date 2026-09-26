package com.ssafy.aicc.identity.application;

import java.time.Instant;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.identity.domain.AuthIdentity;
import com.ssafy.aicc.identity.domain.AuthProvider;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.repository.UserRepository;

/**
 * 자체 가입·로그인의 트랜잭션 경계.
 *
 * <p>{@link IdentityProvisioningTransaction} 과 같은 자리다 - 패키지 비공개 컴포넌트가
 * {@code @Transactional} 을 들고, 바깥의 서비스가 예외를 업무 오류로 옮긴다.
 */
@Component
class LocalAccountTransaction {

	private final UserRepository userRepository;
	private final AuthIdentityRepository authIdentityRepository;
	private final PasswordEncoder passwordEncoder;
	private final IdentityOutbox outbox;

	LocalAccountTransaction(
			UserRepository userRepository,
			AuthIdentityRepository authIdentityRepository,
			PasswordEncoder passwordEncoder,
			IdentityOutbox outbox
	) {
		this.userRepository = userRepository;
		this.authIdentityRepository = authIdentityRepository;
		this.passwordEncoder = passwordEncoder;
		this.outbox = outbox;
	}

	@Transactional(readOnly = true)
	boolean isHandleAvailable(String normalizedHandle) {
		return !userRepository.existsByHandleIgnoringCase(normalizedHandle);
	}

	/**
	 * 새 계정을 만든다.
	 *
	 * <p>먼저 확인하고 넣지만 그것만 믿지 않는다. 같은 아이디로 동시에 두 번 들어오면
	 * 둘 다 「비어 있다」를 보고 진행할 수 있어서, 최종 판정은
	 * {@code uk_users_handle}·{@code uk_auth_provider_user} unique 가 한다.
	 * 위반은 {@code DataIntegrityViolationException} 으로 올라가고 바깥에서 옮긴다.
	 */
	@Transactional
	IdentityProvisioningResult create(
			String normalizedHandle,
			String rawPassword,
			String nickname,
			Instant now
	) {
		if (userRepository.existsByHandleIgnoringCase(normalizedHandle)) {
			throw new BusinessException(IdentityErrorCode.HANDLE_ALREADY_EXISTS);
		}
		if (userRepository.existsByNicknameIgnoreCase(nickname)) {
			throw new BusinessException(IdentityErrorCode.NICKNAME_ALREADY_EXISTS);
		}

		User user = userRepository.save(User.create(nickname, normalizedHandle, now));
		AuthIdentity identity = authIdentityRepository.saveAndFlush(AuthIdentity.createLocal(
				user,
				normalizedHandle,
				passwordEncoder.encode(rawPassword),
				now
		));
		outbox.appendUserCreated(user.getId());
		return toResult(identity, true);
	}

	/**
	 * 아이디와 비밀번호를 확인한다.
	 *
	 * <p>아이디가 없을 때와 비밀번호가 틀렸을 때 <b>같은 오류</b>를 낸다. 다르게 주면
	 * 어떤 아이디가 가입돼 있는지 확인하는 도구가 된다.
	 *
	 * <p>OAuth 로 만든 계정은 {@code password_hash} 가 null 이므로 여기서 걸린다 -
	 * 구글로 가입한 사람이 같은 아이디로 비밀번호 로그인을 시도해도 통과하지 못한다.
	 */
	@Transactional
	IdentityProvisioningResult authenticate(String normalizedHandle, String rawPassword, Instant now) {
		Optional<AuthIdentity> found =
				authIdentityRepository.findByProviderAndProviderUserId(AuthProvider.LOCAL, normalizedHandle);
		if (found.isEmpty()) {
			throw new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS);
		}

		AuthIdentity identity = found.get();
		String storedHash = identity.getPasswordHash();
		if (storedHash == null || !passwordEncoder.matches(rawPassword, storedHash)) {
			throw new BusinessException(IdentityErrorCode.INVALID_CREDENTIALS);
		}

		identity.recordSuccessfulLogin(null, now);
		return toResult(identity, false);
	}

	private IdentityProvisioningResult toResult(AuthIdentity identity, boolean newlyCreated) {
		User user = identity.getUser();
		return new IdentityProvisioningResult(
				user.getId(),
				identity.getProvider(),
				identity.getProviderUserId(),
				user.getRole(),
				user.getStatus(),
				newlyCreated
		);
	}
}
