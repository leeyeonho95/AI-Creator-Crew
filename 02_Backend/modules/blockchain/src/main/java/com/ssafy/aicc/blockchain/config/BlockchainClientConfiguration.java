package com.ssafy.aicc.blockchain.config;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.regex.Pattern;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(BlockchainProperties.class)
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class BlockchainClientConfiguration {

	public static final String LISTENER_REST_CLIENT = "blockchainListenerRestClient";
	public static final String RPC_REST_CLIENT = "blockchainRpcRestClient";
	private static final String INTERNAL_API_KEY_HEADER = "X-Internal-Api-Key";
	private static final Pattern CONTRACT_ADDRESS = Pattern.compile("^0x[0-9a-fA-F]{40}$");

	@Bean(LISTENER_REST_CLIENT)
	RestClient blockchainListenerRestClient(BlockchainProperties properties) {
		BlockchainProperties.Listener listener = properties.listener();
		validateListener(properties);

		return RestClient.builder()
				.baseUrl(listener.baseUrl().toString())
				.defaultHeader(INTERNAL_API_KEY_HEADER, listener.internalApiKey())
				.requestFactory(requestFactory(listener.connectTimeout(), listener.readTimeout()))
				.build();
	}

	@Bean(RPC_REST_CLIENT)
	RestClient blockchainRpcRestClient(BlockchainProperties properties) {
		BlockchainProperties.Rpc rpc = properties.rpc();
		validateRpc(properties);
		validateContracts(properties);
		validatePolling(properties);

		return RestClient.builder()
				.baseUrl(rpc.url().toString())
				.requestFactory(requestFactory(rpc.connectTimeout(), rpc.readTimeout()))
				.build();
	}

	private static JdkClientHttpRequestFactory requestFactory(Duration connectTimeout, Duration readTimeout) {
		HttpClient httpClient = HttpClient.newBuilder()
				.connectTimeout(connectTimeout)
				.build();
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
		requestFactory.setReadTimeout(readTimeout);
		return requestFactory;
	}

	private static void validateListener(BlockchainProperties properties) {
		if (properties.chainId() <= 0) {
			throw new IllegalStateException("CHAIN_ID must be greater than zero");
		}
		if (properties.confirmations() <= 0) {
			throw new IllegalStateException("CHAIN_CONFIRMATIONS must be greater than zero");
		}

		BlockchainProperties.Listener listener = properties.listener();
		if (listener == null) {
			throw new IllegalStateException("Blockchain listener configuration is required");
		}
		validateHttpUri(listener.baseUrl(), "CHAIN_LISTENER_BASE_URL");
		if (listener.internalApiKey() == null || listener.internalApiKey().isBlank()) {
			throw new IllegalStateException("INTERNAL_KEY is required when blockchain integration is enabled");
		}
		validatePositiveDuration(listener.connectTimeout(), "CHAIN_LISTENER_CONNECT_TIMEOUT");
		validatePositiveDuration(listener.readTimeout(), "CHAIN_LISTENER_READ_TIMEOUT");
	}

	private static void validateRpc(BlockchainProperties properties) {
		BlockchainProperties.Rpc rpc = properties.rpc();
		if (rpc == null) {
			throw new IllegalStateException("Blockchain RPC configuration is required");
		}
		validateHttpUri(rpc.url(), "CHAIN_RPC_URL");
		validatePositiveDuration(rpc.connectTimeout(), "CHAIN_RPC_CONNECT_TIMEOUT");
		validatePositiveDuration(rpc.readTimeout(), "CHAIN_RPC_READ_TIMEOUT");
	}

	private static void validateContracts(BlockchainProperties properties) {
		BlockchainProperties.Contracts contracts = properties.contracts();
		if (contracts == null || contracts.crewTokenAddress() == null
				|| !CONTRACT_ADDRESS.matcher(contracts.crewTokenAddress()).matches()) {
			throw new IllegalStateException("CONTRACT_TOKEN_ADDRESS must be an Ethereum address");
		}
		if (properties.workRegistration() == null) {
			throw new IllegalStateException("Blockchain work registration configuration is required");
		}
		if (properties.workRegistration().enabled()
				&& (contracts.workRegistryAddress() == null
						|| !CONTRACT_ADDRESS.matcher(contracts.workRegistryAddress()).matches())) {
			throw new IllegalStateException(
					"CONTRACT_WORK_ADDRESS must be an Ethereum address when work registration is enabled");
		}
		validatePositiveDuration(
				properties.workRegistration().submissionDelay(),
				"WORK_REGISTRATION_SUBMISSION_DELAY");
		if (properties.workRegistration().submissionBatchSize() <= 0) {
			throw new IllegalStateException("WORK_REGISTRATION_SUBMISSION_BATCH_SIZE must be greater than zero");
		}
		validatePositiveDuration(
				properties.workRegistration().reconciliationDelay(),
				"WORK_REGISTRATION_RECONCILIATION_DELAY");
		if (properties.workRegistration().reconciliationBatchSize() <= 0) {
			throw new IllegalStateException("WORK_REGISTRATION_RECONCILIATION_BATCH_SIZE must be greater than zero");
		}
	}

	private static void validatePolling(BlockchainProperties properties) {
		BlockchainProperties.Polling polling = properties.polling();
		if (polling == null) {
			throw new IllegalStateException("Blockchain polling configuration is required");
		}
		validatePositiveDuration(polling.fixedDelay(), "CHAIN_RECEIPT_POLL_DELAY");
		if (polling.batchSize() <= 0) {
			throw new IllegalStateException("CHAIN_RECEIPT_POLL_BATCH_SIZE must be greater than zero");
		}
	}

	private static void validateHttpUri(URI uri, String propertyName) {
		if (uri == null || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
			throw new IllegalStateException(propertyName + " must be an HTTP(S) URI");
		}
	}

	private static void validatePositiveDuration(Duration duration, String propertyName) {
		if (duration == null || duration.isZero() || duration.isNegative()) {
			throw new IllegalStateException(propertyName + " must be greater than zero");
		}
	}
}
