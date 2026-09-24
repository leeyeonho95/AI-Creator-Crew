package com.ssafy.aicc.artwork.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration.Command;
import com.ssafy.aicc.artwork.generated.GeneratedArtworkRegistration.Registered;
import com.ssafy.aicc.artwork.generated.GeneratedImageUnavailableException;
import com.ssafy.aicc.artwork.service.ArtworkSummaryQuery;
import com.ssafy.aicc.artwork.service.ArtworkSummaryQuery.Summary;
import com.ssafy.aicc.artwork.service.StyleDirectory;
import com.ssafy.aicc.artwork.service.StyleDirectory.ActiveStyle;
import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * Artwork 내부 API(MSA 3a, 상위 설계 §4.2) — 작품 요약(단건·배치)과 Studio 생성물 등록.
 *
 * <p><b>키는 여기서 본다</b>(필터·원본 URI 접두사로 막지 않는다 — {@code /%69nternal/}, {@code /internal;a=b/}
 * 같은 경로가 건너뛴 적이 있다). 키가 설정되지 않은 실행에서는 모든 요청을 거절하되 기동은 막지 않는다 — 운영
 * app 단독 배포에 키가 없어도 뜨게. Gateway 는 {@code /internal/**} 을 막으므로 사설망에서만 온다.
 *
 * <p>전환기에는 app 이 답한다({@code aicc.artwork.internal-api.enabled}, 기본 켜짐). 3b 에서 artwork-service 로
 * 옮기면 그쪽만 켠다.
 */
@RestController
@RequestMapping("/internal/v1/artworks")
@ConditionalOnProperty(prefix = "aicc.artwork.internal-api", name = "enabled", havingValue = "true")
class ArtworkInternalController {

	private static final Logger log = LoggerFactory.getLogger(ArtworkInternalController.class);

	/** 한 번에 묻는 작품 수 상한. 투표 화면 한 장·랭킹 한 페이지가 수십 건이다 */
	static final int MAX_BATCH = 100;

	private final ArtworkSummaryQuery summaries;
	private final GeneratedArtworkRegistration registration;
	private final StyleDirectory styles;
	private final byte[] expectedKey;

	ArtworkInternalController(
			ArtworkSummaryQuery summaries,
			GeneratedArtworkRegistration registration,
			StyleDirectory styles,
			@Value("${aicc.artwork.internal-api.key:}") String key
	) {
		this.summaries = summaries;
		this.registration = registration;
		this.styles = styles;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 Artwork 내부 API 가 모든 요청을 거절한다");
		}
	}

	/** 활성 화풍 목록(4단계). 투표·랭킹이 쓴다. 순서는 {@code sort_order, id} */
	@GetMapping("/styles")
	ApiResponse<StyleList> activeStyles(@RequestHeader(value = "X-Internal-Api-Key", required = false) String key) {
		requireKey(key);
		return ApiResponse.of(new StyleList(styles.activeStyles()));
	}

	/** 없는 작품은 404 */
	@GetMapping("/{artworkId}/summary")
	ApiResponse<Summary> summary(
			@PathVariable("artworkId") long artworkId,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		requireKey(key);
		return ApiResponse.of(summaries.find(List.of(artworkId)).stream().findFirst()
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND)));
	}

	/** 없는 번호는 빼고 돌려준다. 순서는 작품 번호 오름차순, 같은 번호는 한 번만 */
	@PostMapping("/summaries:batch-get")
	ApiResponse<SummaryList> summaries(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) BatchGetRequest request
	) {
		requireKey(key);
		if (request == null || request.artworkIds() == null || request.artworkIds().contains(null)) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "artworkIds is required");
		}
		Set<Long> ids = new LinkedHashSet<>(request.artworkIds());
		if (ids.size() > MAX_BATCH) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "artworkIds must not exceed " + MAX_BATCH);
		}
		return ApiResponse.of(new SummaryList(summaries.find(ids)));
	}

	/**
	 * Studio 생성물을 미출품(숨김) 작품으로 등록한다. 같은 창작자·같은 바이트면 새로 만들지 않고 있던 번호를
	 * {@code reused=true} 로 준다 — 재시도해도 안전하다.
	 *
	 * <p>객체를 읽을 수 없으면 409. 다시 보내도 같으므로 부른 쪽은 잡을 실패로 닫는다(같은 프로세스에서 부르던 때와
	 * 같은 동작이다).
	 */
	@PostMapping("/generated")
	ApiResponse<Registered> generated(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key,
			@RequestBody(required = false) GeneratedRequest request
	) {
		requireKey(key);
		if (request == null || !request.valid()) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "invalid generated artwork");
		}
		try {
			return ApiResponse.of(registration.register(new Command(
					request.creatorId(), request.objectKey(), request.title(), request.prompt(),
					request.modelName(), request.seed(),
					request.width() == null ? 0 : request.width(), request.height() == null ? 0 : request.height())));
		} catch (GeneratedImageUnavailableException exception) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "generated image is unavailable");
		}
	}

	private void requireKey(String key) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
	}

	record BatchGetRequest(List<Long> artworkIds) {
	}

	record SummaryList(List<Summary> items) {
	}

	record StyleList(List<ActiveStyle> items) {
	}

	/** 길이는 {@code artworks}·{@code artwork_generation_metadata} 열 크기다. 넘치면 DB 오류(500) 대신 400 */
	record GeneratedRequest(
			long creatorId,
			String objectKey,
			String title,
			String prompt,
			String modelName,
			String seed,
			Integer width,
			Integer height
	) {

		boolean valid() {
			return creatorId > 0
					&& present(objectKey, 1024) && !objectKey.contains("..")
					&& present(title, 150)
					&& present(prompt, Integer.MAX_VALUE)
					&& present(modelName, 150)
					&& (seed == null || seed.length() <= 100)
					&& (width == null || width >= 0) && (height == null || height >= 0);
		}

		private static boolean present(String value, int max) {
			return value != null && !value.isBlank() && value.length() <= max;
		}
	}
}
