package com.ssafy.aicc.studio.adapter;

import java.util.Optional;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.application.SpentEventDecoder;
import com.ssafy.aicc.blockchain.client.ChainRpcClient;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;
import com.ssafy.aicc.blockchain.config.BlockchainProperties;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.service.StudioBurnVerifier;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain.remote", name = "enabled",
		havingValue = "false", matchIfMissing = true)
class LocalStudioBurnVerifier implements StudioBurnVerifier {
	private final SpentEventDecoder decoder;
	private final ObjectProvider<BlockchainProperties> propertiesProvider;
	private final ObjectProvider<ChainRpcClient> rpcProvider;

	LocalStudioBurnVerifier(SpentEventDecoder decoder,
			ObjectProvider<BlockchainProperties> propertiesProvider,
			ObjectProvider<ChainRpcClient> rpcProvider) {
		this.decoder = decoder;
		this.propertiesProvider = propertiesProvider;
		this.rpcProvider = rpcProvider;
	}

	@Override
	public boolean verify(String walletAddress, String txHash, int holdAmount) {
		BlockchainProperties properties = propertiesProvider.getIfAvailable();
		ChainRpcClient rpc = rpcProvider.getIfAvailable();
		if (properties == null || rpc == null || properties.contracts().crewTokenAddress() == null
				|| properties.contracts().crewTokenAddress().isBlank()) {
			throw new BusinessException(CommonErrorCode.EXTERNAL_SERVICE_UNAVAILABLE,
					"지금은 결제를 확인할 수 없습니다.");
		}
		Optional<RpcTransactionReceipt> receipt = rpc.getTransactionReceipt(txHash);
		if (receipt.isEmpty()) return false;
		if (!decoder.isStudioGenerateBurn(receipt.get(), properties.contracts().crewTokenAddress(),
				walletAddress, holdAmount)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED,
					"결제 영수증을 확인하지 못했습니다.");
		}
		return true;
	}
}
