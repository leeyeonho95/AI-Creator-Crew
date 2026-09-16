package com.ssafy.aicc.blockchain.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.blockchain.domain.BlockchainReferenceType;
import com.ssafy.aicc.blockchain.domain.BlockchainRequest;
import com.ssafy.aicc.blockchain.domain.BlockchainRequestType;
import com.ssafy.aicc.blockchain.repository.BlockchainRequestRepository;

@Service
public class DefaultAccruedRewardService implements AccruedRewardService {

	private static final String SIGNUP_REWARD_AMOUNT = "40";
	private static final String PAYLOAD_VERSION = "v1";
	private static final Pattern WALLET_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	private final BlockchainRequestRepository blockchainRequestRepository;

	public DefaultAccruedRewardService(BlockchainRequestRepository blockchainRequestRepository) {
		this.blockchainRequestRepository = blockchainRequestRepository;
	}

	@Override
	@Transactional
	public AccruedRewardResult requestSignupReward(Long userId, String walletAddress) {
		if (userId == null || userId <= 0) {
			throw new IllegalArgumentException("userId must be greater than zero");
		}

		String normalizedAddress = normalizeWalletAddress(walletAddress);
		String requestId = "reward:accrued:" + normalizedAddress;
		String canonicalPayload = String.join(
				"|",
				BlockchainRequestType.ACCRUED_REWARD.name(),
				PAYLOAD_VERSION,
				normalizedAddress,
				SIGNUP_REWARD_AMOUNT
		);
		String payloadHash = sha256(canonicalPayload);

		int inserted = blockchainRequestRepository.insertRequestedIfAbsent(
				requestId,
				BlockchainRequestType.ACCRUED_REWARD.name(),
				BlockchainReferenceType.WALLET.name(),
				normalizedAddress,
				canonicalPayload,
				payloadHash
		);

		BlockchainRequest request = blockchainRequestRepository.findByRequestId(requestId)
				.orElseGet(() -> blockchainRequestRepository
						.findByRequestTypeAndReferenceTypeAndReferenceId(
								BlockchainRequestType.ACCRUED_REWARD,
								BlockchainReferenceType.WALLET,
								normalizedAddress)
						.orElseThrow(BlockchainIdempotencyConflictException::new));

		if (!requestId.equals(request.getRequestId())
				|| !canonicalPayload.equals(request.getCanonicalPayload())
				|| !payloadHash.equals(request.getPayloadHash())) {
			throw new BlockchainIdempotencyConflictException();
		}

		return new AccruedRewardResult(
				request.getId(),
				request.getRequestId(),
				request.getStatus(),
				inserted == 1
		);
	}

	private static String normalizeWalletAddress(String walletAddress) {
		if (walletAddress == null || !WALLET_ADDRESS.matcher(walletAddress).matches()) {
			throw new IllegalArgumentException("walletAddress must be a 20-byte hexadecimal address");
		}
		return walletAddress.toLowerCase(Locale.ROOT);
	}

	private static String sha256(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
