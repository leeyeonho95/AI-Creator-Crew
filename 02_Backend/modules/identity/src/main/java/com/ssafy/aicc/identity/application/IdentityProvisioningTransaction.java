package com.ssafy.aicc.identity.application;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.identity.domain.AuthIdentity;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.repository.AuthIdentityRepository;
import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.repository.UserRepository;

@Component
class IdentityProvisioningTransaction {

	private final UserRepository userRepository;
	private final AuthIdentityRepository authIdentityRepository;
	private final IdentityOutbox outbox;

	IdentityProvisioningTransaction(
			UserRepository userRepository,
			AuthIdentityRepository authIdentityRepository,
			IdentityOutbox outbox
	) {
		this.userRepository = userRepository;
		this.authIdentityRepository = authIdentityRepository;
		this.outbox = outbox;
	}

	@Transactional
	IdentityProvisioningResult provision(
			AuthenticatedExternalIdentity externalIdentity,
			String initialNickname,
			Instant authenticatedAt
	) {
		return authIdentityRepository.findByProviderAndProviderUserId(
					externalIdentity.provider(),
					externalIdentity.providerUserId()
			)
				.map(identity -> recordLogin(identity, externalIdentity.providerEmail(), authenticatedAt, false))
				.orElseGet(() -> createUser(externalIdentity, initialNickname, authenticatedAt));
	}

	@Transactional
	Optional<IdentityProvisioningResult> recordExistingLogin(
			AuthenticatedExternalIdentity externalIdentity,
			Instant authenticatedAt
	) {
		return authIdentityRepository.findByProviderAndProviderUserId(
					externalIdentity.provider(),
					externalIdentity.providerUserId()
			)
				.map(identity -> recordLogin(identity, externalIdentity.providerEmail(), authenticatedAt, false));
	}

	private IdentityProvisioningResult createUser(
			AuthenticatedExternalIdentity externalIdentity,
			String initialNickname,
			Instant authenticatedAt
	) {
		User user = userRepository.save(User.create(initialNickname, authenticatedAt));
		// handle 은 id 로 만든다. save 로 id 를 받은 뒤에 채워야 한다.
		// 안 채우면 이 사용자만 handle 이 null 이라 `/u/:handle` 주소가 깨진다.
		user.assignDefaultHandle(authenticatedAt);
		AuthIdentity identity = authIdentityRepository.saveAndFlush(AuthIdentity.create(
				user,
				externalIdentity.provider(),
				externalIdentity.providerUserId(),
				externalIdentity.providerEmail(),
				authenticatedAt
		));
		// 같은 트랜잭션이다. 가입이 롤백되면 이벤트도 사라진다(msa-identity-service.md §6.2)
		outbox.appendUserCreated(user.getId());
		return toResult(identity, true);
	}

	private IdentityProvisioningResult recordLogin(
			AuthIdentity identity,
			String providerEmail,
			Instant authenticatedAt,
			boolean newlyCreated
	) {
		identity.recordSuccessfulLogin(providerEmail, authenticatedAt);
		return toResult(identity, newlyCreated);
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
