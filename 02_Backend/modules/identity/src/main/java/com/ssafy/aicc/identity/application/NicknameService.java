package com.ssafy.aicc.identity.application;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.UserRepository;

@Service
public class NicknameService {

	private final UserRepository userRepository;
	private final NicknameUpdateTransaction updateTransaction;

	public NicknameService(UserRepository userRepository, NicknameUpdateTransaction updateTransaction) {
		this.userRepository = userRepository;
		this.updateTransaction = updateTransaction;
	}

	@Transactional(readOnly = true)
	public boolean isAvailable(String nickname) {
		String normalized = normalize(nickname);
		return !userRepository.existsByNicknameIgnoreCase(normalized);
	}

	public CurrentUserResult update(Long userId, String nickname) {
		String normalized = normalize(nickname);
		try {
			return updateTransaction.update(userId, normalized, Instant.now());
		} catch (DataIntegrityViolationException conflict) {
			throw new BusinessException(IdentityErrorCode.NICKNAME_ALREADY_EXISTS);
		}
	}

	private String normalize(String nickname) {
		try {
			return User.normalizeNickname(nickname);
		} catch (IllegalArgumentException invalidNickname) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}
}
