package com.ssafy.aicc.artwork.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.client.AiAnalysisClient;
import com.ssafy.aicc.artwork.client.AiAnalysisClientException;
import com.ssafy.aicc.artwork.client.AiAnalysisResponse;
import com.ssafy.aicc.artwork.client.AiAnalysisResult;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.error.ArtworkErrorCode;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.web.dto.WorkAnalysisResponse.Classification;
import com.ssafy.aicc.common.error.BusinessException;

/**
 * 등록 <b>전</b> 초안 분류(`docs/업로드_즉시분류_계획.md`).
 *
 * <p>올리기 화면에서 고른 파일을 그대로 받아 화풍을 알려준다. 등록 화면이 대표 화풍을 적어야
 * 하는데 그 시점에는 작품 행도 올라간 객체도 없기 때문이다.
 *
 * <p><b>아무것도 저장하지 않는다.</b> 작품 행을 만들지 않고 MinIO 에도 두지 않는다.
 * 등록하지 않고 떠난 사용자의 쓰레기가 안 쌓이고, 치우는 배치도 필요 없다. 등록 경로
 * (`POST /works` → presigned PUT → `upload-complete`)는 한 줄도 바뀌지 않는다.
 *
 * <p>비용은 하나다 — 같은 이미지가 망을 두 번 탄다(분류 한 번, 등록 한 번). 1024² PNG 가
 * 1.3MB 이고 EC2 안쪽 구간이라 감수한다.
 *
 * <p>등록 <b>후</b>의 결과는 여기가 아니라 {@link ArtworkAnalysisService} 가 준다. 그쪽은
 * DB 에 쌓인 것을 읽고, 여기는 매번 새로 돌린다.
 */
@Service
public class DraftClassificationService {

	private static final Logger log = LoggerFactory.getLogger(DraftClassificationService.class);

	/** 대표 화풍을 바꿀 수 있는 횟수. 세는 컬럼이 없어 고정이다 — {@link ArtworkAnalysisService} 와 같다. */
	private static final int STYLE_CHANGE_LIMIT = 1;

	private final ObjectProvider<AiAnalysisClient> clients;
	private final TagRepository tags;

	public DraftClassificationService(ObjectProvider<AiAnalysisClient> clients, TagRepository tags) {
		this.clients = clients;
		this.tags = tags;
	}

	public Classification classify(byte[] image, String filename) {
		if (image == null || image.length == 0) {
			throw new BusinessException(ArtworkErrorCode.INVALID_IMAGE, "이미지가 비어 있습니다.");
		}
		// aicc.ai.enabled=false 면 클라이언트 빈이 아예 없다(@ConditionalOnProperty).
		// 필수 주입으로 두면 기능을 끈 환경에서 컨텍스트가 안 뜬다.
		AiAnalysisClient client = clients.getIfAvailable();
		if (client == null) {
			throw new BusinessException(ArtworkErrorCode.AI_ANALYSIS_UNAVAILABLE);
		}

		// 초안에는 작품 id 가 없다. ML 이 그대로 되돌려주고 클라이언트가 대조하므로,
		// 매번 새 값을 줘야 남의 응답을 자기 것으로 읽는 일이 없다.
		AiAnalysisResult result;
		try {
			result = client.analyze(image, filename, "draft-" + UUID.randomUUID());
		} catch (AiAnalysisClientException exception) {
			// **여기서 옮기지 않으면 500 이 나간다.** 등록 뒤 경로는 워커가 이 예외를 받아
			// 잡을 실패로 내리지만, 초안은 사람이 기다리는 요청이라 받아 줄 워커가 없다.
			// 화면은 503 을 말풍선으로 받아 「잠시 뒤 다시」를 띄운다 — 원인 불명 오류보다 낫다.
			log.warn("초안 분류 실패: {}", exception.failure());
			throw new BusinessException(
					ArtworkErrorCode.AI_ANALYSIS_UNAVAILABLE, "지금은 분류할 수 없습니다.");
		}
		return toClassification(result.response());
	}

	private Classification toClassification(AiAnalysisResponse response) {
		// 태깅이 실패하면 축이 전부 비어 온다. primary 가 null 이면 화면은
		// 「AI 가 판단하지 못함」으로 읽고 사용자가 직접 고르게 한다.
		if (response.tagging() == null || !"ok".equals(response.tagging().status())) {
			return new Classification(null, List.of(), List.of(), List.of(), safety(response), STYLE_CHANGE_LIMIT);
		}

		Classification.StyleGuess primary = response.tags().style().stream()
				.findFirst()
				.flatMap(style -> find(TagCategory.STYLE, style.code())
						.map(tag -> new Classification.StyleGuess(
								// **숫자 id 다.** 화면은 이 값을 /api/styles 의 id 와 맞춰보고
								// 등록할 때 Number() 로 바꾼다. 코드(style-1)를 주면 NaN 이 된다.
								String.valueOf(tag.getId()),
								confidence(style.confidence()))))
				.orElse(null);

		List<String> secondary = new ArrayList<>();
		List<String> names = new ArrayList<>();
		response.tags().style().forEach(tag -> find(TagCategory.STYLE, tag.code())
				.ifPresent(found -> names.add(found.getDisplayName())));
		collect(TagCategory.SUBJECT, response.tags().subject(), secondary, names);
		collect(TagCategory.MOOD, response.tags().mood(), secondary, names);

		// **VLM 이 낸 키워드도 싣는다.** 화면은 이 목록을 해시태그 후보로 그리고
		// 사용자가 손본 뒤 그대로 등록에 보낸다 — 빠뜨리면 hybrid 를 켜도
		// 「사물·환경」 태그가 등록 화면에 안 나온다.
		//
		// 사전 태그와 한 칸에 섞는 것은 화면 계약(`ClassificationSchema.tags`)이 그렇다.
		// 축 정보는 secondary 가 따로 들고 있다.
		if (response.freeTags() != null) {
			response.freeTags().stream()
					.filter(tag -> tag != null && !tag.isBlank())
					.map(String::trim)
					.filter(tag -> !names.contains(tag))
					.forEach(names::add);
		}

		return new Classification(
				primary,
				// 대표 외 후보 화풍을 ML 이 주지 않는다. 화면은 빈 배열을 「서버가 확신함」으로 읽는다.
				List.of(),
				secondary,
				names,
				safety(response),
				STYLE_CHANGE_LIMIT);
	}

	private void collect(
			TagCategory category,
			List<AiAnalysisResponse.TagResult> results,
			List<String> secondary,
			List<String> names
	) {
		for (AiAnalysisResponse.TagResult result : results) {
			// 사전에 없는 코드는 **조용히 건너뛴다.** 등록 뒤 경로(AiAnalysisResultService)는
			// 같은 상황에서 던지는데, 거기는 DB 에 쓰기 때문이다. 여기는 보여주기만 하므로
			// 하나가 낯설다고 화면 전체를 못 띄우게 할 이유가 없다.
			find(category, result.code()).ifPresent(tag -> {
				secondary.add(String.valueOf(tag.getId()));
				names.add(tag.getDisplayName());
			});
		}
	}

	private Optional<Tag> find(TagCategory category, String code) {
		return tags.findByCategoryAndCode(category, code).filter(Tag::isActive);
	}

	/**
	 * 유해 판정.
	 *
	 * <p><b>지금은 사실상 늘 {@code review} 다.</b> `engine=clip` 에는 판정기가 없어 ML 이
	 * {@code status=failed} · {@code decision=review} 를 돌려준다. 화면에 보여주기만 하고
	 * 공개 여부의 게이트로 쓰지 않는다 — 쓰면 모든 작품이 보류된다.
	 */
	private static Classification.Safety safety(AiAnalysisResponse response) {
		String decision = response.moderation() == null ? null : response.moderation().decision();
		if (decision == null) {
			return new Classification.Safety("review", "판정하지 못했습니다.");
		}
		// ML 은 allow|review|block, 화면 스키마는 pass|review|block 이다. 하나만 이름이 다르다.
		String verdict = switch (decision) {
			case "allow" -> "pass";
			case "block" -> "block";
			default -> "review";
		};
		return new Classification.Safety(
				verdict, "review".equals(verdict) ? "사람 확인이 필요합니다." : null);
	}

	private static double confidence(BigDecimal value) {
		return value == null ? 0d : value.doubleValue();
	}
}
