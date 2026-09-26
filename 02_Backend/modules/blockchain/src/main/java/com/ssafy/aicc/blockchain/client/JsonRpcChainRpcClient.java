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

	/** `PaidUnlock.hasAccess(uint256,address)`. 인자 둘을 32바이트씩 왼쪽 0 채움 */
	private static final String HAS_ACCESS_SELECTOR = "0xced14198";

	/** keccak256("today()") — CrewToken 의 KST 일자 번호. */
	private static final String TODAY_SELECTOR = "0xb74e452b";

	/** keccak256("dailyRewarded(address,uint32)") — 그 날 이미 지급된 양. */
	private static final String DAILY_REWARDED_SELECTOR = "0x60b242ed";

	/** keccak256("DAILY_REWARD_CAP()") — 주소당 하루 상한. */
	private static final String DAILY_REWARD_CAP_SELECTOR = "0x3a9a4530";

	/** keccak256("PAIR_REWARD_RATE()") — 투표 한 쌍당 지급액. */
	private static final String PAIR_REWARD_RATE_SELECTOR = "0xb88dc057";

	/**
	 * keccak256("requests(uint256)") — MentoringEscrow 의 public mapping getter. 구조체 칸 여섯 개(mentee, mentor, styleId,
	 * amount, deadline, status)를 32바이트 워드로 나란히 돌려준다.
	 */
	private static final String ESCROW_REQUESTS_SELECTOR = "0x81d12c58";
	private static final int ESCROW_REQUEST_WORDS = 6;
	private static final Pattern WORDS = Pattern.compile("^0x(?:[0-9a-fA-F]{64})+$");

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

	@Override
	public boolean promptHasAccess(String unlockAddress, long workId, String buyerAddress) {
		validateAddress(unlockAddress);
		validateAddress(buyerAddress);
		String data = HAS_ACCESS_SELECTOR
				+ String.format("%064x", workId)
				+ "0".repeat(24) + buyerAddress.substring(2).toLowerCase(Locale.ROOT);
		RpcQuantityResponse response = execute(
				new JsonRpcCallRequest(JSON_RPC_VERSION, REQUEST_ID, CALL,
						List.of(new CallObject(unlockAddress, data), "latest")),
				RpcQuantityResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());
		// bool 은 32바이트 워드로 온다. 0 이 아니면 참이다
		return parseWord(response.result()).signum() != 0;
	}

	@Override
	public long tokenToday(String tokenAddress) {
		BigInteger today = callWord(tokenAddress, TODAY_SELECTOR);
		if (today.signum() < 0 || today.compareTo(MAX_LONG) > 0) {
			throw invalidResponse();
		}
		return today.longValue();
	}

	@Override
	public BigInteger tokenDailyRewarded(String tokenAddress, String holderAddress, long day) {
		validateAddress(holderAddress);
		if (day < 0 || day > 0xFFFF_FFFFL) {
			// uint32 를 넘는 값은 컨트랙트가 표현할 수 없다. 보내기 전에 막는다
			throw invalidResponse();
		}
		String data = DAILY_REWARDED_SELECTOR
				+ padWord(holderAddress.substring(2).toLowerCase(Locale.ROOT))
				+ padWord(Long.toHexString(day));
		return callWord(tokenAddress, data);
	}

	@Override
	public BigInteger tokenDailyRewardCap(String tokenAddress) {
		return callWord(tokenAddress, DAILY_REWARD_CAP_SELECTOR);
	}

	@Override
	public BigInteger tokenPairRewardRate(String tokenAddress) {
		return callWord(tokenAddress, PAIR_REWARD_RATE_SELECTOR);
	}

	@Override
	public int mentoringEscrowStatus(String escrowAddress, BigInteger escrowRequestId) {
		validateAddress(escrowAddress);
		if (escrowRequestId == null || escrowRequestId.signum() <= 0 || escrowRequestId.bitLength() > 256) {
			throw invalidResponse();
		}
		RpcQuantityResponse response = execute(
				new JsonRpcCallRequest(JSON_RPC_VERSION, REQUEST_ID, CALL,
						List.of(new CallObject(escrowAddress, ESCROW_REQUESTS_SELECTOR
								+ padWord(escrowRequestId.toString(16))), "latest")),
				RpcQuantityResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());
		String result = response.result();
		if (result == null || !WORDS.matcher(result).matches() || result.length() != 2 + 64 * ESCROW_REQUEST_WORDS) {
			throw invalidResponse();
		}
		BigInteger status = new BigInteger(result.substring(2 + 64 * (ESCROW_REQUEST_WORDS - 1)), 16);
		if (status.compareTo(BigInteger.valueOf(4)) > 0) {
			throw invalidResponse();
		}
		return status.intValueExact();
	}

	/** 인자 없는 호출은 selector 가 곧 data 다. 인자가 있으면 부르는 쪽이 붙여서 넘긴다. */
	private BigInteger callWord(String tokenAddress, String data) {
		validateAddress(tokenAddress);
		RpcQuantityResponse response = execute(
				new JsonRpcCallRequest(JSON_RPC_VERSION, REQUEST_ID, CALL,
						List.of(new CallObject(tokenAddress, data), "latest")),
				RpcQuantityResponse.class);
		validateEnvelope(response == null ? null : response.jsonrpc(), response == null ? null : response.id());
		throwIfRpcError(response.error());
		return parseWord(response.result());
	}

	/** ABI 인자 하나는 32바이트 워드다. 왼쪽을 0 으로 채운다. */
	private static String padWord(String hexWithoutPrefix) {
		return "0".repeat(64 - hexWithoutPrefix.length()) + hexWithoutPrefix;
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
