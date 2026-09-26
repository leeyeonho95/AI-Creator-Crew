package com.ssafy.aicc.identity.application;

import java.time.Instant;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.repository.UserRepository;

@Component
class NicknameUpdateTransaction {

	private final UserRepository userRepository;
	private final IdentityOutbox outbox;

	NicknameUpdateTransaction(UserRepository userRepository, IdentityOutbox outbox) {
		this.userRepository = userRepository;
		this.outbox = outbox;
	}

	@Transactional
	CurrentUserResult update(Long userId, String nickname, Instant now) {
		User user = userRepository.findById(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		if (userRepository.existsByNicknameIgnoreCaseAndIdNot(nickname, userId)) {
			throw new BusinessException(IdentityErrorCode.NICKNAME_ALREADY_EXISTS);
		}
		user.changeNickname(nickname, now);
		userRepository.flush();
		outbox.appendProfileChanged(user.getId());
		return new CurrentUserResult(
				user.getId(),
				user.getNickname(),
				user.handleOrDefault(),
				user.getRole(),
				user.getStatus(),
				user.getWalletAddress()
		);
	}
}
