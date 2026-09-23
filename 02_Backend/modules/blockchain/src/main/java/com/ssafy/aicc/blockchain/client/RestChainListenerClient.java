package com.ssafy.aicc.blockchain.client;

import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.blockchain.config.BlockchainClientConfiguration;

@Component
@ConditionalOnProperty(prefix = "aicc.blockchain", name = "enabled", havingValue = "true")
public class RestChainListenerClient implements ChainListenerClient {

	private static final Pattern TRANSACTION_HASH = Pattern.compile("^0x[0-9a-fA-F]{64}$");
	private static final String PENDING = "pending";

	private final RestClient restClient;

	public RestChainListenerClient(
			@Qualifier(BlockchainClientConfiguration.LISTENER_REST_CLIENT) RestClient restClient
	) {
		this.restClient = restClient;
	}

	@Override
	public ListenerSubmissionResponse claimAccruedReward(AccruedRewardRequest request) {
		return submit("/ops/reward/accrued", request);
	}

	@Override
	public ListenerSubmissionResponse claimSessionReward(SessionRewardRequest request) {
		return submit("/ops/reward/session-claim", request);
	}

	@Override
	public ListenerSubmissionResponse claimGameReward(GameRewardRequest request) {
		return submit("/ops/reward/game", request);
	}

	@Override
	public ListenerSubmissionResponse registerWork(WorkRegistrationRequest request) {
		return submit("/ops/work/register", request);
	}

	@Override
	public ListenerSubmissionResponse releaseMentoring(MentoringReleaseRequest request) {
		return submit("/ops/mentoring/release", request);
	}

	@Override
	public ListenerSubmissionResponse refundMentoring(MentoringRefundRequest request) {
		return submit("/ops/mentoring/refund", request);
	}

	private ListenerSubmissionResponse submit(String uri, Object request) {
		try {
			ListenerSubmissionResponse response = restClient.post()
					.uri(uri)
					.body(request)
					.retrieve()
					.body(ListenerSubmissionResponse.class);

			if (!isValid(response)) {
				throw new ChainListenerException(
						ChainListenerFailure.INVALID_RESPONSE, null, null, null);
			}
			return response;
		} catch (RestClientResponseException exception) {
			throw fromHttpError(exception);
		} catch (ResourceAccessException exception) {
			ChainListenerFailure failure = hasCause(exception, HttpTimeoutException.class)
					|| hasCause(exception, SocketTimeoutException.class)
					? ChainListenerFailure.TIMEOUT
					: ChainListenerFailure.UNAVAILABLE;
			throw new ChainListenerException(failure, null, null, exception);
		} catch (RestClientException exception) {
			throw new ChainListenerException(
					ChainListenerFailure.UNAVAILABLE, null, null, exception);
		}
	}

	private static boolean isValid(ListenerSubmissionResponse response) {
		return response != null
				&& response.txHash() != null
				&& TRANSACTION_HASH.matcher(response.txHash()).matches()
				&& PENDING.equalsIgnoreCase(response.status());
	}

	private static ChainListenerException fromHttpError(RestClientResponseException exception) {
		int status = exception.getStatusCode().value();
		String externalCode = extractExternalCode(exception);
		ChainListenerFailure failure = switch (status) {
			case 400 -> ChainListenerFailure.REJECTED;
			case 409 -> ChainListenerFailure.CONFLICT;
			default -> ChainListenerFailure.UNAVAILABLE;
		};
		return new ChainListenerException(failure, status, externalCode, exception);
	}

	private static String extractExternalCode(RestClientResponseException exception) {
		try {
			ListenerErrorResponse response = exception.getResponseBodyAs(ListenerErrorResponse.class);
			return response == null ? null : response.resolvedCode();
		} catch (RestClientException | IllegalStateException ignored) {
			return null;
		}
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

	private record ListenerErrorResponse(String code, ListenerError error) {
		String resolvedCode() {
			return code != null ? code : error == null ? null : error.code();
		}
	}

	private record ListenerError(String code) {
	}
}
