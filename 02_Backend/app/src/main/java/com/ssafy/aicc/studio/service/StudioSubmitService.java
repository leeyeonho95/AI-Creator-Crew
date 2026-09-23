package com.ssafy.aicc.studio.service;

import java.math.BigInteger;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkOrigin;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.studio.application.GeneratedImageUrlPort;
import com.ssafy.aicc.studio.dto.StudioSubmitRequest;
import com.ssafy.aicc.studio.dto.StudioSubmitResponse;

/**
 * 스튜디오에서 만든 그림을 출품한다(`docs/스튜디오_출품_계획.md`).
 *
 * <p><b>이게 없어서 생긴 일.</b> 확인 화면의 등록 버튼이
 * {@code POST /api/studio/works/{id}/submit} 을 부르는데 서버에 없어서 404 였다.
 * 그림은 만들어졌고 태그도 붙었는데 <b>출품만 안 됐다.</b>
 *
 * <p><b>본질은 숨김을 푸는 것이다.</b> 생성물은 만들어질 때 감춰진다 — 그러지 않으면
 * {@code GET /api/works/{id}/download} 가 permitAll 이라 소각도 판정도 거치기 전에
 * 순차 id 를 찍어 본 제3자가 원본을 내려받는다. 나머지(설명·태그·공개범위)는 부속이다.
 *
 * <p><b>여러 모듈을 조립하므로 app 에 둔다.</b> 작품·태그는 artwork, 주소는 studio 에 있고
 * 도메인 모듈끼리는 Gradle 의존이 막혀 있다({@link StudioSettleService} 와 같은 판단).
 */
@Service
public class StudioSubmitService {

	private static final Logger log = LoggerFactory.getLogger(StudioSubmitService.class);

	/** 파일 업로드 경로와 같은 상한이다({@code ArtworkCatalogService.MAX_SELECTED_HASHTAGS}). */
	private static final int MAX_HASHTAGS = 10;

	private final ArtworkRepository artworks;
	private final ArtworkGenerationMetadataRepository metadata;
	private final ArtworkTagRepository appliedTags;
	private final TagRepository tags;
	private final GeneratedImageUrlPort imageUrls;
	private final Clock clock;

	public StudioSubmitService(
			ArtworkRepository artworks,
			ArtworkGenerationMetadataRepository metadata,
			ArtworkTagRepository appliedTags,
			TagRepository tags,
			GeneratedImageUrlPort imageUrls,
			Clock clock
	) {
		this.artworks = artworks;
		this.metadata = metadata;
		this.appliedTags = appliedTags;
		this.tags = tags;
		this.imageUrls = imageUrls;
		this.clock = clock;
	}

	@Transactional
	public StudioSubmitResponse submit(long userId, long workId, StudioSubmitRequest request) {
		Artwork artwork = artworks.findByIdForUpdate(workId)
				// 남의 작품은 없는 것과 같다. 403 을 주면 그 id 가 있다는 사실이 샌다.
				.filter(found -> found.getCreatorId() != null && found.getCreatorId() == userId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));

		if (artwork.getOrigin() != ArtworkOrigin.GENERATED) {
			// 파일로 올린 작품은 POST /api/works 로 출품한다. 두 경로를 섞지 않는다.
			throw new BusinessException(
					CommonErrorCode.CONFLICT, "스튜디오에서 만든 작품이 아닙니다.");
		}

		// **멱등하다.** 두 번 눌러도 같은 답이다 — 화면이 재시도하거나 뒤로 갔다 오는 자리다.
		if (!artwork.isHidden()) {
			return response(artwork);
		}

		Long styleTagId = styleTagId(request.styleId());
		artwork.submitGenerated(blankToNull(request.title()), styleTagId,
				blankToNull(request.description()), OffsetDateTime.now(clock));
		applyHashtags(artwork, request.tags());
		applyPromptDisclosure(artwork, request);

		log.info("스튜디오 작품을 출품했습니다 workId={} userId={}", workId, userId);
		return response(artwork);
	}

	/**
	 * 대표 화풍.
	 *
	 * <p>화면은 <b>AI 가 정한 값을 그대로 돌려보낸다</b> — 사용자가 못 고른다. 매칭 기준이라
	 * 고를 수 있으면 유리한 리그로 옮길 수 있기 때문이다.
	 *
	 * <p>분석이 아직 안 끝났으면 화면이 목록의 첫 화풍을 보낸다. 그것도 받는다 —
	 * 여기서 막으면 사용자가 이유를 모른 채 튕긴다.
	 */
	private Long styleTagId(String styleId) {
		if (styleId == null || styleId.isBlank()) {
			return null;
		}
		long id;
		try {
			id = Long.parseLong(styleId.trim());
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED, "화풍 id 가 올바르지 않습니다.");
		}
		return tags.findById(id)
				.filter(tag -> tag.getCategory() == TagCategory.STYLE)
				.filter(Tag::isActive)
				.map(Tag::getId)
				.orElseThrow(() -> new BusinessException(
						CommonErrorCode.VALIDATION_FAILED, "고를 수 없는 화풍입니다."));
	}

	/**
	 * 사람이 손본 해시태그를 붙인다.
	 *
	 * <p><b>AI 가 붙인 축 태그(STYLE·SUBJECT·MOOD)는 건드리지 않는다.</b> 파일 업로드 경로와
	 * 같은 규칙이고, {@code AiAnalysisResultService} 가 재분석 때 {@code source='AI'} 인
	 * 해시태그만 지우는 것도 그래서다.
	 */
	private void applyHashtags(Artwork artwork, List<String> values) {
		if (values == null || values.isEmpty()) {
			return;
		}
		LinkedHashSet<String> codes = new LinkedHashSet<>();
		for (String value : values) {
			String code = hashtagCode(value);
			if (code != null) {
				codes.add(code);
			}
		}
		if (codes.size() > MAX_HASHTAGS) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "해시태그는 %d개까지입니다.".formatted(MAX_HASHTAGS));
		}

		Set<String> already = appliedTags.findAllByIdArtworkId(artwork.getId()).stream()
				.map(link -> link.getTag().getCode())
				.collect(java.util.stream.Collectors.toCollection(java.util.HashSet::new));

		for (String code : codes) {
			// 이미 붙어 있으면 건너뛴다. AI 가 같은 낱말을 자유 태그로 붙였을 수 있다.
			if (!already.add(code)) {
				continue;
			}
			Tag tag = tags.findByCategoryAndCode(TagCategory.HASHTAG, code)
					.orElseGet(() -> tags.save(Tag.create(TagCategory.HASHTAG, code, code)));
			appliedTags.save(ArtworkTag.assign(artwork, tag, false, TagSource.USER, null));
		}
	}

	/**
	 * 프롬프트 공개 범위와 값.
	 *
	 * <p>⚠️ <b>화면이 소문자로 보낸다.</b> 파일 업로드 경로는 대문자를 받는데 이 경로만
	 * 다르다. {@code valueOf} 를 그냥 부르면 {@code IllegalArgumentException} 이 나고
	 * 500 이 된다.
	 */
	private void applyPromptDisclosure(Artwork artwork, StudioSubmitRequest request) {
		ArtworkGenerationMetadata found = metadata.findById(artwork.getId()).orElse(null);
		if (found == null) {
			// 생성 경로가 항상 같이 넣는다. 없으면 데이터가 어긋난 것이라 조용히 넘기지 않는다.
			log.error("생성 메타데이터가 없습니다 workId={}", artwork.getId());
			return;
		}
		found.overwriteGeneration(blankToNull(request.prompt()), blankToNull(request.model()));

		PromptVisibility visibility = visibility(request.promptVisibility());
		BigInteger price = null;
		if (visibility == PromptVisibility.FOR_SALE) {
			price = price(request.promptPrice());
		} else if (request.promptPrice() != null && !request.promptPrice().isBlank()) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "판매 프롬프트가 아니면 가격을 지정할 수 없습니다.");
		}
		found.changePromptDisclosure(visibility, price);
	}

	private static PromptVisibility visibility(String raw) {
		if (raw == null || raw.isBlank()) {
			// 안 보냈으면 생성 때 값(PRIVATE)을 그대로 둔다 — 실수로 공개되지 않는 쪽이 안전하다.
			return PromptVisibility.PRIVATE;
		}
		try {
			return PromptVisibility.valueOf(raw.trim().toUpperCase(Locale.ROOT));
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "프롬프트 공개 범위가 올바르지 않습니다.");
		}
	}

	private static BigInteger price(String raw) {
		try {
			BigInteger price = new BigInteger(raw == null ? "" : raw.trim());
			if (price.signum() <= 0) {
				throw new NumberFormatException();
			}
			return price;
		} catch (NumberFormatException exception) {
			throw new BusinessException(
					CommonErrorCode.VALIDATION_FAILED, "판매 프롬프트 가격은 양의 정수여야 합니다.");
		}
	}

	/**
	 * {@code ArtworkUploadService.normalizeHashtag} 와 <b>같은 규칙</b>이다.
	 *
	 * <p>다르면 사람이 친 「도시 거리」와 다른 경로의 「도시거리」가 서로 다른 태그로 갈린다.
	 * 사람 입력과 달리 거절하지 않고 null 을 돌려준다 — 낱말 하나 때문에 출품을 막지 않는다.
	 */
	private static String hashtagCode(String value) {
		if (value == null) {
			return null;
		}
		String code = value.trim();
		if (code.startsWith("#")) {
			code = code.substring(1);
		}
		code = code.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
		return code.isBlank() || code.contains(",") || code.contains(".") ? null : code;
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private StudioSubmitResponse response(Artwork artwork) {
		return new StudioSubmitResponse(
				String.valueOf(artwork.getId()),
				imageUrls.mediumUrl(artwork.getImageObjectKey()),
				artwork.getImageWidth(),
				artwork.getImageHeight());
	}
}
