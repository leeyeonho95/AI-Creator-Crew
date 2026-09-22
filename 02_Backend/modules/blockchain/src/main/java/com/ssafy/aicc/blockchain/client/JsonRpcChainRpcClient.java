package com.ssafy.aicc.blockchain.client;

import java.math.BigInteger;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.Locale;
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
	private static final String CALL = "eth_call";

	/** keccak256("balanceOf(address)") 앞 4바이트. */
	private static final String BALANCE_OF_SELECTOR = "0x70a08231";

	/** eth_call 반환값은 32바이트 워드다. 0x + 64자리. */
	private static final Pattern WORD = Pattern.compile("^0x[0-9a-fA-F]{64}$");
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
				result.transactionHash(), blockNumber, result.blockHash(), result.to(), successful,
				parseLogs(result.logs())));
	}

	private static List<RpcLog> parseLogs(List<RpcLogResult> logs) {
		if (logs == null) {
			throw invalidResponse();
		}
		return logs.stream().map(log -> {
			if (log == null || log.address() == null || !CONTRACT_ADDRESS.matcher(log.address()).matches()
					|| log.topics() == null || log.data() == null || !log.data().matches("^0x(?:[0-9a-fA-F]{2})*$")) {
				throw invalidResponse();
			}
			for (String topic : log.topics()) {
				if (topic == null || !WORD.matcher(topic).matches()) {
					throw invalidResponse();
				}
			}
			return new RpcLog(log.address(), List.copyOf(log.topics()), log.data());
		}).toList();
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

	@Override
	public BigInteger tokenBalanceOf(String tokenAddress, String holderAddress) {
		validateAddress(tokenAddress);
		validateAddress(holderAddress);
		// ABI: selector + address 를 32바이트로 왼쪽 0 채움. 주소는 20바이트라 24자리를 채운다.
		String data = BALANCE_OF_SELECTOR + "0".repeat(24) + holderAddress.substring(2).toLowerCase(Locale.ROOT);
		RpcQuantityResponse response = execute(
				new JsonRpcCallRequest(JSON_RPC_VERSION, REQUEST_ID, CALL,
						List.of(new CallObject(tokenAddress, data), "latest")),
				RpcQuantityResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());
		return parseWord(response.result());
	}

	private <T> T execute(Object request, Class<T> responseType) {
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

	private static void validateAddress(String address) {
		if (address == null || !CONTRACT_ADDRESS.matcher(address).matches()) {
			throw invalidResponse();
		}
	}

	/**
	 * 32바이트 워드를 그대로 읽는다. {@code parseQuantity} 를 쓸 수 없다 — 그쪽은 앞자리 0을
	 * 거부하고 {@code long} 상한을 넘기면 예외를 던지는데, 18 decimals 잔액은 둘 다에 걸린다.
	 */
	private static BigInteger parseWord(String value) {
		if (value == null || !WORD.matcher(value).matches()) {
			throw invalidResponse();
		}
		return new BigInteger(value.substring(2), 16);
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

	/** eth_call 의 params 는 객체와 문자열이 섞여 있어 {@code List<String>} 에 담기지 않는다. */
	private record JsonRpcCallRequest(String jsonrpc, int id, String method, List<Object> params) {
	}

	private record CallObject(String to, String data) {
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
			String status,
			List<RpcLogResult> logs
	) {
	}

	private record RpcLogResult(
			String address,
			List<String> topics,
			String data
	) {
	}

	private record JsonRpcError(Integer code) {
	}
}
