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
import com.ssafy.aicc.identity.outbox.IdentityOutbox;
import com.ssafy.aicc.identity.outbox.IdentityOutboxProperties;
import com.ssafy.aicc.identity.repository.UserRepository;

@Service
public class WalletLinkService {

	private final UserRepository userRepository;
	private final IdentityOutbox outbox;
	private final IdentityOutboxProperties outboxProperties;

	public WalletLinkService(
			UserRepository userRepository,
			IdentityOutbox outbox,
			IdentityOutboxProperties outboxProperties
	) {
		this.userRepository = userRepository;
		this.outbox = outbox;
		this.outboxProperties = outboxProperties;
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

		Instant linkedAt = Instant.now();
		user.linkWallet(walletAddress, linkedAt);
		try {
			userRepository.flush();
		} catch (DataIntegrityViolationException conflict) {
			throw new BusinessException(IdentityErrorCode.WALLET_ALREADY_LINKED);
		}
		// 같은 트랜잭션이다. 지갑 연결이 롤백되면 이벤트도 사라지고, 커밋되면 이벤트가 반드시 남는다.
		// 최초 연결에서만 기록한다 — 같은 지갑 재연결은 위에서 이미 돌아갔다.
		if (outboxProperties.walletLinkedEnabled()) {
			outbox.appendWalletLinked(userId, walletAddress, linkedAt);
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
