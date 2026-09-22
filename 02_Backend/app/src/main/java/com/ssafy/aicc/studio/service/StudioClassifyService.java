package com.ssafy.aicc.studio.service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.client.AiAnalysisClient;
import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.service.AiAnalysisResultCache;
import com.ssafy.aicc.artwork.storage.ArtworkImageInspector;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse;

/**
 * 출품 전 대표 화풍 미리보기(`POST /api/studio/classify`).
 *
 * <p><b>아무것도 저장하지 않는다.</b> 작품 행도 MinIO 객체도 만들지 않는다. 사용자가 제목과
 * 프롬프트를 쓰는 동안 화면에 「이 그림은 이 화풍으로 보인다」를 적어 주기 위한 읽기 전용
 * 경로다. 실제 화풍은 출품 뒤 워커가 다시 정해 덮어쓴다.
 *
 * <p>응답을 {@link WorkAnalysisResponse.Classification} 으로 돌려주는 이유는 화면이 이미
 * 그 모양을 읽고 있기 때문이다(프론트 `ClassificationSchema`). 등록 화면과 확인 화면이 같은
 * 스키마를 쓰면 한쪽만 바뀌는 일이 없다.
 *
 * <p>검증은 업로드와 <b>같은 자를 쓴다</b>({@link ArtworkImageInspector}). 여기서 통과한
 * 그림이 출품에서 거부되면 사용자가 이유를 알 수 없다.
 */
@Service
@ConditionalOnProperty(prefix = "aicc.ai", name = "enabled", havingValue = "true")
public class StudioClassifyService {

	/** 화면 스키마의 「한 번 바꿀 수 있다」. {@code ArtworkAnalysisService} 와 같은 값이어야 한다. */
	private static final int STYLE_CHANGE_LIMIT = 1;

	private final AiAnalysisClient client;
	private final ArtworkImageInspector inspector;
	private final TagRepository tags;
	private final AiAnalysisResultCache cache;

	public StudioClassifyService(AiAnalysisClient client, ArtworkImageInspector inspector,
			TagRepository tags, AiAnalysisResultCache cache) {
		this.client = client;
		this.inspector = inspector;
		this.tags = tags;
		this.cache = cache;
	}

	/**
	 * 같은 그림을 두 번 분석하지 않기 위해 결과를 캐시에 남긴다.
	 *
	 * <p>출품하면 워커가 같은 sha256 으로 찾아 쓴다. 사용자가 확인 화면에서 제목을 쓰는 동안
	 * 시간이 흐르므로 TTL 은 넉넉하다(기본 1시간). 화면에서 되돌아가 다시 올려도 두 번째부터는
	 * ml 을 부르지 않는다.
	 */
	public WorkAnalysisResponse.Classification classify(byte[] image, String filename, String contentType) {
		ArtworkImageInspector.InspectedImage inspected = inspector.inspect(image, contentType);

		AiAnalysisResult cached = cache.find(inspected.sha256()).orElse(null);
		if (cached != null) return toClassification(cached.response());

		// ML 이 받은 이름을 그대로 되돌려주고 클라이언트가 그것을 대조한다. 작품 id 가 없으므로
		// 이미지 해시로 만든다 — 같은 그림이면 같은 이름이라 로그에서 묶어 보기도 좋다.
		String requestId = "draft-" + inspected.sha256();
		AiAnalysisResult result = client.analyze(image, filename, inspected.contentType(), requestId);
		cache.put(inspected.sha256(), result);
		return toClassification(result.response());
	}

	private WorkAnalysisResponse.Classification toClassification(AiAnalysisResponse response) {
		// 화풍은 정확히 하나다. AiAnalysisResultService.storeAxis 가 그렇지 않은 응답을 거부한다.
		AiAnalysisResponse.TagResult style = response.tags().style().isEmpty()
				? null : response.tags().style().get(0);

		WorkAnalysisResponse.Classification.StyleGuess primary = style == null ? null
				: new WorkAnalysisResponse.Classification.StyleGuess(
						style.code(), confidence(style.confidence()));

		List<String> secondary = Stream.concat(
						response.tags().subject().stream(), response.tags().mood().stream())
				.map(AiAnalysisResponse.TagResult::code)
				.toList();

		return new WorkAnalysisResponse.Classification(
				primary,
				// 대표 외 후보를 주지 않는다. 화면은 빈 배열을 「서버가 확신함」으로 읽는다.
				List.of(),
				secondary,
				displayNames(Stream.concat(
						style == null ? Stream.<String>empty() : Stream.of(style.code()),
						secondary.stream()).toList()),
				safety(response.moderation()),
				STYLE_CHANGE_LIMIT);
	}

	/**
	 * 코드를 화면에 보일 이름으로 바꾼다.
	 *
	 * <p>카탈로그에 없는 코드는 <b>코드 그대로 둔다.</b> 미리보기 하나 때문에 등록을 막을 이유가
	 * 없고, 진짜 거부는 출품 뒤 {@code AiAnalysisResultService} 가 같은 코드를 못 찾을 때 한다.
	 */
	private List<String> displayNames(List<String> codes) {
		if (codes.isEmpty()) return List.of();
		Map<String, String> names = tags.findAll().stream()
				.filter(tag -> tag.getCategory() != TagCategory.HASHTAG)
				.collect(Collectors.toMap(Tag::getCode, Tag::getDisplayName, (first, second) -> first));
		return codes.stream().map(code -> names.getOrDefault(code, code)).toList();
	}

	/**
	 * 유해 판정을 화면 어휘로 옮긴다. {@code ArtworkAnalysisService.safety} 와 같은 규칙이다.
	 *
	 * <p>배포 기본값인 {@code TAG_ENGINE=clip} 에는 판정기가 없어 사실상 늘 {@code review} 다.
	 * 여기서 막지 않는다 — 막으면 아무것도 출품되지 않는다. 화면에 보여주기만 한다.
	 */
	private static WorkAnalysisResponse.Classification.Safety safety(AiAnalysisResponse.ModerationResult moderation) {
		String decision = moderation == null ? null : moderation.decision();
		String verdict = switch (decision == null ? "review" : decision) {
			case "allow" -> "pass";
			case "block" -> "block";
			default -> "review";
		};
		return new WorkAnalysisResponse.Classification.Safety(
				verdict, "review".equals(verdict) ? "사람 확인이 필요합니다." : null);
	}

	private static double confidence(BigDecimal value) {
		return value == null ? 0d : value.doubleValue();
	}
}
