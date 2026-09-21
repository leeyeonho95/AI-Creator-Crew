package com.ssafy.aicc.blockchain.application;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;

import org.bouncycastle.jcajce.provider.digest.Keccak;
import org.springframework.stereotype.Component;

import com.ssafy.aicc.blockchain.client.ChainRpcException;
import com.ssafy.aicc.blockchain.client.ChainRpcFailure;
import com.ssafy.aicc.blockchain.client.RpcLog;
import com.ssafy.aicc.blockchain.client.RpcTransactionReceipt;

@Component
public class WorkRegistrationEventDecoder {

	private static final String EVENT_SIGNATURE =
			"WorkRegistered(uint256,uint8,address,bytes32,bytes32,uint8,string,uint40)";
	private static final String EVENT_TOPIC = "0x" + HexFormat.of().formatHex(
			new Keccak.Digest256().digest(EVENT_SIGNATURE.getBytes(StandardCharsets.UTF_8)));
	private static final BigInteger MAX_UINT8 = BigInteger.valueOf(255);

	public WorkRegistrationEvent decode(
			RpcTransactionReceipt receipt,
			String workRegistryAddress,
			WorkRegistrationReceiptExpectation expectation
	) {
		List<RpcLog> matching = receipt.logs().stream()
				.filter(log -> workRegistryAddress.equalsIgnoreCase(log.address()))
				.filter(log -> !log.topics().isEmpty())
				.filter(log -> EVENT_TOPIC.equalsIgnoreCase(log.topics().get(0)))
				.toList();
		if (matching.size() != 1) {
			throw invalidResponse();
		}

		List<String> topics = matching.get(0).topics();
		if (topics.size() != 4) {
			throw invalidResponse();
		}
		BigInteger workId = word(topics.get(1));
		BigInteger styleId = word(topics.get(2));
		String creatorAddress = indexedAddress(topics.get(3));
		if (workId.signum() <= 0
				|| styleId.compareTo(MAX_UINT8) > 0
				|| styleId.intValue() != expectation.styleId()
				|| !creatorAddress.equalsIgnoreCase(expectation.creatorAddress())) {
			throw invalidResponse();
		}
		return new WorkRegistrationEvent(workId);
	}

	private static BigInteger word(String value) {
		try {
			return new BigInteger(value.substring(2), 16);
		} catch (RuntimeException exception) {
			throw invalidResponse();
		}
	}

	private static String indexedAddress(String value) {
		String word = value.substring(2);
		if (!word.startsWith("0".repeat(24))) {
			throw invalidResponse();
		}
		return "0x" + word.substring(24);
	}

	private static ChainRpcException invalidResponse() {
		return new ChainRpcException(ChainRpcFailure.INVALID_RESPONSE, null, null);
	}
}
