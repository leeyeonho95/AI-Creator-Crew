package com.ssafy.aicc.identity.application;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.repository.UserRepository;

@Service
public class CurrentUserQueryService {

	private final UserRepository userRepository;

	public CurrentUserQueryService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Transactional(readOnly = true)
	public CurrentUserResult findActiveUser(Long userId) {
		User user = userRepository.findById(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));
		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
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
