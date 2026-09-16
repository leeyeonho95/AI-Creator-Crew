package com.ssafy.aicc.blockchain.client;

import java.math.BigInteger;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.ssafy.aicc.blockchain.config.BlockchainClientConfiguration;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class JsonRpcChainRpcClient implements ChainRpcClient {

	private static final int REQUEST_ID = 1;
	private static final String JSON_RPC_VERSION = "2.0";
	private static final String GET_RECEIPT = "eth_getTransactionReceipt";
	private static final String GET_BLOCK_NUMBER = "eth_blockNumber";
	private static final Pattern TRANSACTION_HASH = Pattern.compile("^0x[0-9a-fA-F]{64}$");
	private static final Pattern BLOCK_HASH = Pattern.compile("^0x[0-9a-fA-F]{64}$");
	private static final Pattern CONTRACT_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");
	private static final BigInteger MAX_LONG = BigInteger.valueOf(Long.MAX_VALUE);

	private final RestClient restClient;

	public JsonRpcChainRpcClient(
			@Qualifier(BlockchainClientConfiguration.RPC_REST_CLIENT) RestClient restClient
	) {
		this.restClient = restClient;
	}

	@Override
	public Optional<RpcTransactionReceipt> getTransactionReceipt(String txHash) {
		validateTransactionHash(txHash);
		RpcReceiptResponse response = execute(
				new JsonRpcRequest(JSON_RPC_VERSION, REQUEST_ID, GET_RECEIPT, List.of(txHash)),
				RpcReceiptResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());

		if (response.result() == null) {
			return Optional.empty();
		}

		RpcReceiptResult result = response.result();
		if (!txHash.equalsIgnoreCase(result.transactionHash())) {
			throw invalidResponse();
		}
		long blockNumber = parseQuantity(result.blockNumber());
		if (result.blockHash() == null || !BLOCK_HASH.matcher(result.blockHash()).matches()
				|| result.to() == null || !CONTRACT_ADDRESS.matcher(result.to()).matches()) {
			throw invalidResponse();
		}
		boolean successful;
		if ("0x1".equals(result.status())) {
			successful = true;
		} else if ("0x0".equals(result.status())) {
			successful = false;
		} else {
			throw invalidResponse();
		}
		return Optional.of(new RpcTransactionReceipt(
				result.transactionHash(), blockNumber, result.blockHash(), result.to(), successful));
	}

	@Override
	public long getLatestBlockNumber() {
		RpcQuantityResponse response = execute(
				new JsonRpcRequest(JSON_RPC_VERSION, REQUEST_ID, GET_BLOCK_NUMBER, List.of()),
				RpcQuantityResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());
		return parseQuantity(response.result());
	}

	private <T> T execute(JsonRpcRequest request, Class<T> responseType) {
		try {
			return restClient.post()
					.body(request)
					.retrieve()
					.body(responseType);
		} catch (ResourceAccessException exception) {
			ChainRpcFailure failure = hasCause(exception, HttpTimeoutException.class)
					|| hasCause(exception, SocketTimeoutException.class)
					? ChainRpcFailure.TIMEOUT
					: ChainRpcFailure.UNAVAILABLE;
			throw new ChainRpcException(failure, null, exception);
		} catch (RestClientException exception) {
			throw new ChainRpcException(ChainRpcFailure.UNAVAILABLE, null, exception);
		}
	}

	private static void validateTransactionHash(String txHash) {
		if (txHash == null || !TRANSACTION_HASH.matcher(txHash).matches()) {
			throw invalidResponse();
		}
	}

	private static void validateEnvelope(String jsonrpc, Integer id) {
		if (!JSON_RPC_VERSION.equals(jsonrpc) || id == null || id != REQUEST_ID) {
			throw invalidResponse();
		}
	}

	private static void throwIfRpcError(JsonRpcError error) {
		if (error != null) {
			throw new ChainRpcException(ChainRpcFailure.RPC_ERROR, error.code(), null);
		}
	}

	private static long parseQuantity(String value) {
		if (value == null || !value.matches("^0x(?:0|[1-9a-fA-F][0-9a-fA-F]*)$")) {
			throw invalidResponse();
		}
		BigInteger parsed = new BigInteger(value.substring(2), 16);
		if (parsed.compareTo(MAX_LONG) > 0) {
			throw invalidResponse();
		}
		return parsed.longValue();
	}

	private static ChainRpcException invalidResponse() {
		return new ChainRpcException(ChainRpcFailure.INVALID_RESPONSE, null, null);
	}

	private static boolean hasCause(Throwable throwable, Class<? extends Throwable> causeType) {
		Throwable current = throwable;
		while (current != null) {
			if (causeType.isInstance(current)) {
				return true;
			}
			current = current.getCause();
		}
		return false;
	}

	private record JsonRpcRequest(String jsonrpc, int id, String method, List<String> params) {
	}

	private record RpcReceiptResponse(String jsonrpc, Integer id, RpcReceiptResult result, JsonRpcError error) {
	}

	private record RpcQuantityResponse(String jsonrpc, Integer id, String result, JsonRpcError error) {
	}

	private record RpcReceiptResult(
			String transactionHash,
			String blockNumber,
			String blockHash,
			String to,
			String status
	) {
	}

	private record JsonRpcError(Integer code) {
	}
}
