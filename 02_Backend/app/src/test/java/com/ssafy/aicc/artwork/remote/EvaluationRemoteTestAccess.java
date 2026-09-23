package com.ssafy.aicc.artwork.remote;

import java.net.URI;
import java.time.Duration;

import tools.jackson.databind.ObjectMapper;

import com.ssafy.aicc.artwork.service.ArtworkRatingLookup;
import com.ssafy.aicc.artwork.service.MyArtworkQuery;
import com.ssafy.aicc.artwork.service.PromptUnlockLookup;

/** 테스트 전용. artwork-service 에서만 켜지는 원격 포트 구현을 app 테스트가 직접 만든다 */
public final class EvaluationRemoteTestAccess {

	private static final EvaluationRemoteConfiguration CONFIGURATION = new EvaluationRemoteConfiguration();

	private final EvaluationRemoteClient client;

	private EvaluationRemoteTestAccess(EvaluationRemoteClient client) {
		this.client = client;
	}

	public static EvaluationRemoteTestAccess connect(String baseUrl, String key, ObjectMapper objectMapper) {
		return new EvaluationRemoteTestAccess(CONFIGURATION.evaluationRemoteClient(URI.create(baseUrl), key,
				Duration.ofSeconds(2), Duration.ofSeconds(5), objectMapper));
	}

	public ArtworkRatingLookup ratings() {
		return CONFIGURATION.remoteArtworkRatingLookup(client);
	}

	public MyArtworkQuery myArtworks() {
		return CONFIGURATION.remoteMyArtworkQuery(client);
	}

	public PromptUnlockLookup unlocks() {
		return CONFIGURATION.remotePromptUnlockLookup(client);
	}
}
