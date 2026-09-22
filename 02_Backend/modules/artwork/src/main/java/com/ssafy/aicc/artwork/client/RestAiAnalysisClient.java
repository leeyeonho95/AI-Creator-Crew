package com.ssafy.aicc.artwork.client;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.ssafy.aicc.artwork.config.AiAnalysisClientConfiguration;
import com.ssafy.aicc.artwork.config.AiAnalysisProperties;

@Component
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class RestAiAnalysisClient implements AiAnalysisClient {

	private static final String INTERNAL_KEY_HEADER = "X-Internal-Key";
	private static final String SUPPORTED_SCHEMA_VERSION = "0.2";
	private static final Set<String> COMPONENT_STATUSES = Set.of("ok", "failed");
	private static final Set<String> MODERATION_DECISIONS = Set.of("allow", "review", "block");
	private static final Set<String> MODERATION_CATEGORIES = Set.of("sexual", "violence");
	// These limits belong to schema 0.2. Change them together with SUPPORTED_SCHEMA_VERSION.
	private static final int MAX_SUBJECT_TOP = 2;
	private static final int MAX_SUBJECT_CHILD = 2;
	private static final int MAX_MOOD = 2;
	private static final int MAX_FREE = 7;

	private final RestClient restClient;
	private final AiAnalysisProperties properties;
	private final ObjectMapper objectMapper;

	public RestAiAnalysisClient(
			@Qualifier(AiAnalysisClientConfiguration.AI_ANALYSIS_REST_CLIENT) RestClient restClient,
			AiAnalysisProperties properties,
			ObjectMapper objectMapper
	) {
		this.restClient = restClient;
		this.properties = properties;
		this.objectMapper = objectMapper;
	}

	@Override
	public AiHealthResponse health() {
		AiHealthResponse response = execute(() -> restClient.get()
				.uri("/health")
				.retrieve()
				.body(AiHealthResponse.class));
		if (response == null || response.ok() == null
				|| !SUPPORTED_SCHEMA_VERSION.equals(response.schemaVersion())
				|| response.backend() == null || response.loaded() == null) {
			throw invalidResponse();
		}
		return response;
	}

	@Override
	public AiVocabularyResponse vocabulary() {
		AiVocabularyResponse response = execute(() -> restClient.get()
				.uri("/vocabulary")
				.retrieve()
				.body(AiVocabularyResponse.class));
		if (response == null || !SUPPORTED_SCHEMA_VERSION.equals(response.version())
				|| response.axes() == null || response.moderation() == null) {
			throw invalidResponse();
		}
		return response;
	}

	@Override
	public AiAnalysisResult analyze(URI imageUrl, String artworkId) {
		if (imageUrl == null || artworkId == null || artworkId.isBlank()) {
			throw new IllegalArgumentException("imageUrl and artworkId are required");
		}

		MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
		form.add("image_url", imageUrl.toString());
		form.add("artwork_id", artworkId);
		return send(form, artworkId);
	}

	/**
	 * 저장소에 없는 이미지를 바이트째로 분석한다. <b>출품 전 확인 화면</b>이 쓴다.
	 *
	 * <p>등록 흐름은 MinIO 에 올린 뒤 {@code image_url} 로 분석하지만, 확인 화면은 아직
	 * 작품 행도 객체도 없는 시점이라 줄 주소가 없다. ML 쪽 {@code /analyze} 가 {@code file} 과
	 * {@code image_url} 을 모두 받게 돼 있어(05_ML/tagging/router.py) 폼만 바꾸면 된다.
	 *
	 * <p>{@code requestId} 는 작품 id 가 아니라 이 요청을 가리키는 이름이다. ML 이 받은 값을
	 * 그대로 되돌려주고 응답 검증이 그것을 대조하므로 <b>비워 보낼 수 없다.</b>
	 */
	@Override
	public AiAnalysisResult analyze(byte[] image, String filename, String contentType, String requestId) {
		if (image == null || image.length == 0 || requestId == null || requestId.isBlank()) {
			throw new IllegalArgumentException("image and requestId are required");
		}

		HttpHeaders partHeaders = new HttpHeaders();
		partHeaders.setContentType(contentType == null || contentType.isBlank()
				? MediaType.APPLICATION_OCTET_STREAM : MediaType.parseMediaType(contentType));
		partHeaders.setContentDispositionFormData("file",
				filename == null || filename.isBlank() ? "upload" : filename);

		MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
		form.add("file", new HttpEntity<>(new ByteArrayResource(image), partHeaders));
		form.add("artwork_id", requestId);
		return send(form, requestId);
	}

	private AiAnalysisResult send(MultiValueMap<String, Object> form, String artworkId) {		return post(form, artworkId);
	}

	@Override
	public AiAnalysisResult analyze(byte[] image, String filename, String artworkId) {
		if (image == null || image.length == 0 || artworkId == null || artworkId.isBlank()) {
			throw new IllegalArgumentException("image and artworkId are required");
		}

		MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
		// 파일 파트로 실으려면 ByteArrayResource 여야 한다. 맨 byte[] 를 넣으면
		// Spring 이 filename 없는 일반 파트로 쓰고, 그러면 FastAPI 가 UploadFile 이 아니라
		// 문자열 필드로 읽어 "file 또는 image_url 중 하나가 필요합니다" 400 이 난다.
		form.add("file", new ByteArrayResource(image) {
			@Override
			public String getFilename() {
				return filename == null || filename.isBlank() ? "draft.png" : filename;
			}
		});
		form.add("artwork_id", artworkId);
		return post(form, artworkId);
	}

	/** 두 analyze 가 공유하는 부분. 보내는 파트만 다르고 검증은 같다. */
	private AiAnalysisResult post(MultiValueMap<String, Object> form, String artworkId) {
		String body = execute(() -> restClient.post()
				.uri("/analyze")
				.header(INTERNAL_KEY_HEADER, properties.internalKey())
				.contentType(MediaType.MULTIPART_FORM_DATA)
				.body(form)
				.retrieve()
				.body(String.class));
		if (body == null || body.isBlank()) throw invalidResponse();
		JsonNode raw;
		AiAnalysisResponse response;
		try {
			raw = objectMapper.readTree(body);
			if (raw == null || !raw.isObject()) throw invalidResponse();
			response = objectMapper.treeToValue(raw, AiAnalysisResponse.class);
		} catch (JacksonException exception) {
			throw new AiAnalysisClientException(AiAnalysisFailure.INVALID_RESPONSE, null, exception);
		}
		validateAnalysisResponse(response, raw, artworkId);
		return new AiAnalysisResult(response, raw);
	}

	private static void validateAnalysisResponse(AiAnalysisResponse response, JsonNode raw, String artworkId) {
		if (response == null
				|| !SUPPORTED_SCHEMA_VERSION.equals(response.schemaVersion())
				|| !artworkId.equals(response.artworkId())
				|| response.tags() == null
				|| response.tags().style() == null
				|| response.tags().subject() == null
				|| response.tags().mood() == null
				|| raw.path("tags").size() != 3
				|| response.tagging() == null
				|| !COMPONENT_STATUSES.contains(response.tagging().status())
				|| response.moderation() == null
				|| !COMPONENT_STATUSES.contains(response.moderation().status())
				|| !MODERATION_DECISIONS.contains(response.moderation().decision())
				|| response.moderation().scores() == null
				|| response.moderation().flags() == null
				|| response.model() == null
				|| response.model().tagger() == null
				|| response.model().moderator() == null
				|| response.freeTags() == null
				|| response.freeTags().size() > MAX_FREE
				|| response.elapsedMs() == null
				|| response.elapsedMs() < 0
				|| response.mock() == null) {
			throw invalidResponse();
		}
		validateTags(response.tags().style());
		validateTags(response.tags().subject());
		validateTags(response.tags().mood());
		validateTagStructure(response);
		if (response.moderation().status().equals("failed")
				&& (!response.moderation().decision().equals("review")
						|| !response.moderation().scores().isEmpty()
						|| !response.moderation().flags().isEmpty())) {
			throw invalidResponse();
		}
		if (response.freeTags().stream().anyMatch(tag -> tag == null || tag.isBlank())) {
			throw invalidResponse();
		}
		if (response.moderation().scores().entrySet().stream().anyMatch(entry ->
				!MODERATION_CATEGORIES.contains(entry.getKey()) || entry.getValue() == null
						|| entry.getValue().signum() < 0
						|| entry.getValue().compareTo(java.math.BigDecimal.ONE) > 0)
				|| response.moderation().flags().stream().anyMatch(flag -> !MODERATION_CATEGORIES.contains(flag))
				|| response.timings() != null && response.timings().values().stream()
						.anyMatch(value -> value == null || value < 0)) {
			throw invalidResponse();
		}
	}

	private static void validateTagStructure(AiAnalysisResponse response) {
		var style = response.tags().style();
		var subject = response.tags().subject();
		var mood = response.tags().mood();
		if (style.size() > 1 || mood.size() > MAX_MOOD
				|| style.stream().anyMatch(tag -> tag.parent() != null)
				|| mood.stream().anyMatch(tag -> tag.parent() != null)) {
			throw invalidResponse();
		}
		Set<String> seenCodes = new HashSet<>();
		for (var axis : List.of(style, subject, mood)) {
			for (var tag : axis) {
				if (!seenCodes.add(tag.code())) throw invalidResponse();
			}
		}
		Set<String> topSubjects = new HashSet<>();
		int children = 0;
		for (var tag : subject) {
			if (tag.parent() == null) topSubjects.add(tag.code());
			else children++;
		}
		if (topSubjects.size() > MAX_SUBJECT_TOP || children > MAX_SUBJECT_CHILD
				|| subject.stream().anyMatch(tag -> tag.parent() != null && !topSubjects.contains(tag.parent()))
				|| response.freeParent() != null && !topSubjects.contains(response.freeParent())) {
			throw invalidResponse();
		}
		if (response.tagging().status().equals("ok") && style.size() != 1) throw invalidResponse();
		if (response.tagging().status().equals("failed")
				&& (!style.isEmpty() || !subject.isEmpty() || !mood.isEmpty())) {
			throw invalidResponse();
		}
	}

	private static void validateTags(List<AiAnalysisResponse.TagResult> tags) {
		for (AiAnalysisResponse.TagResult tag : tags) {
			if (tag == null || tag.code() == null || tag.code().isBlank() || tag.confidence() == null
					|| tag.confidence().signum() < 0 || tag.confidence().compareTo(java.math.BigDecimal.ONE) > 0) {
				throw invalidResponse();
			}
		}
	}

	private static <T> T execute(RequestCall<T> call) {
		try {
			return call.execute();
		} catch (AiAnalysisClientException exception) {
			throw exception;
		} catch (RestClientResponseException exception) {
			throw fromHttpError(exception);
		} catch (ResourceAccessException exception) {
			AiAnalysisFailure failure = hasCause(exception, HttpTimeoutException.class)
					|| hasCause(exception, SocketTimeoutException.class)
					? AiAnalysisFailure.TIMEOUT
					: AiAnalysisFailure.UNAVAILABLE;
			throw new AiAnalysisClientException(failure, null, exception);
		} catch (RestClientException exception) {
			throw new AiAnalysisClientException(AiAnalysisFailure.UNAVAILABLE, null, exception);
		}
	}

	private static AiAnalysisClientException fromHttpError(RestClientResponseException exception) {
		int status = exception.getStatusCode().value();
		AiAnalysisFailure failure = switch (status) {
			case 400, 422 -> AiAnalysisFailure.INVALID_REQUEST;
			case 401 -> AiAnalysisFailure.AUTHENTICATION;
			case 502 -> AiAnalysisFailure.IMAGE_FETCH;
			default -> AiAnalysisFailure.UNAVAILABLE;
		};
		return new AiAnalysisClientException(failure, status, exception);
	}

	private static AiAnalysisClientException invalidResponse() {
		return new AiAnalysisClientException(AiAnalysisFailure.INVALID_RESPONSE, null, null);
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

	@FunctionalInterface
	private interface RequestCall<T> {
		T execute();
	}
}
