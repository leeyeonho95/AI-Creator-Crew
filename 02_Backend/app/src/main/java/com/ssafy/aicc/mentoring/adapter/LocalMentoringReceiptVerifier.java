package com.ssafy.aicc.mentoring.adapter;

import java.math.BigInteger;
import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.MentoringRequestedEventDecoder;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.mentoring.service.MentoringReceiptVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class LocalMentoringReceiptVerifier implements MentoringReceiptVerifier {
	private final MentoringRequestedEventDecoder decoder;
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> rpcProvider;

	LocalMentoringReceiptVerifier(MentoringRequestedEventDecoder decoder,
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> rpcProvider) {
		this.decoder = decoder;
		this.propertiesProvider = propertiesProvider;
		this.rpcProvider = rpcProvider;
	}

	@Override
	public EscrowEvidence verifyEscrow(String askerWallet, String mentorWallet, String txHash) {
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient rpc = rpcProvider.getIfAvailable();
		if (properties == null || rpc == null || properties.contracts().mentoringEscrowAddress() == null
				|| properties.contracts().mentoringEscrowAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 예치를 확인할 수 없습니다.");
		}
		Optional<RpcTransactionReceipt> receipt = rpc.getTransactionReceipt(txHash);
		if (receipt.isEmpty()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "예치가 아직 확인되지 않았습니다.");
		}
		MentoringRequestedEventDecoder.Escrowed result = decoder.decode(
				receipt.get(), properties.contracts().mentoringEscrowAddress(), askerWallet, mentorWallet)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.VALIDATION_FAILED, "예치 영수증을 확인하지 못했습니다."));
		return new EscrowEvidence(result.requestId(), result.styleId(), result.price());
	}

	@Override
	public void verifyDecline(BigInteger requestId, String txHash) {
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient rpc = rpcProvider.getIfAvailable();
		if (properties == null || rpc == null || properties.contracts().mentoringEscrowAddress() == null
				|| properties.contracts().mentoringEscrowAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 반환을 확인할 수 없습니다.");
		}
		Optional<RpcTransactionReceipt> receipt = rpc.getTransactionReceipt(txHash);
		if (receipt.isEmpty()) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "반환이 아직 확인되지 않았습니다.");
		}
		if (!decoder.isDeclined(receipt.get(), properties.contracts().mentoringEscrowAddress(), requestId)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "반환 영수증을 확인하지 못했습니다.");
		}
	}
}
