package com.ssafy.aicc.identity.application;

import java.time.Instant;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.identity.domain.User;
import com.ssafy.aicc.identity.domain.UserStatus;
import com.ssafy.aicc.identity.domain.WalletAddress;
import com.ssafy.aicc.identity.error.IdentityErrorCode;
import com.ssafy.aicc.identity.repository.UserRepository;

@Service
public class WalletLinkService {

	private final UserRepository userRepository;

	public WalletLinkService(UserRepository userRepository) {
		this.userRepository = userRepository;
	}

	@Transactional
	public String link(Long userId, String rawWalletAddress) {
		String walletAddress = normalize(rawWalletAddress);
		User user = userRepository.findByIdForWalletUpdate(userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHENTICATED));

		if (user.getStatus() != UserStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN);
		}
		if (walletAddress.equals(user.getWalletAddress())) {
			return walletAddress;
		}
		if (user.getWalletAddress() != null) {
			throw new BusinessException(IdentityErrorCode.WALLET_MISMATCH);
		}
		if (userRepository.existsByWalletAddress(walletAddress)) {
			throw new BusinessException(IdentityErrorCode.WALLET_ALREADY_LINKED);
		}

		user.linkWallet(walletAddress, Instant.now());
		try {
			userRepository.flush();
		} catch (DataIntegrityViolationException conflict) {
			throw new BusinessException(IdentityErrorCode.WALLET_ALREADY_LINKED);
		}
		return walletAddress;
	}

	private String normalize(String walletAddress) {
		try {
			return WalletAddress.normalize(walletAddress);
		} catch (IllegalArgumentException invalidWalletAddress) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}
}
