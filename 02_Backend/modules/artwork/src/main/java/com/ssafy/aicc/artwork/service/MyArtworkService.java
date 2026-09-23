package com.ssafy.aicc.artwork.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.domain.Artwork;
import com.ssafy.aicc.artwork.domain.ArtworkGenerationMetadata;
import com.ssafy.aicc.artwork.domain.ArtworkStatus;
import com.ssafy.aicc.artwork.domain.ArtworkTag;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.domain.TagSource;
import com.ssafy.aicc.artwork.web.dto.MyArtworkListResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkUpdateResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkVisibilityResponse;
import com.ssafy.aicc.artwork.web.dto.UpdateMyArtworkRequest;
import com.ssafy.aicc.artwork.repository.ArtworkGenerationMetadataRepository;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.artwork.repository.ArtworkTagRepository;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/*
 * 클래스 전체에 읽기 전용 트랜잭션을 걸지 않는다(3b 마일스톤 🔴). artwork-service 에서는 Rating·열람권·내 출품작을
 * Evaluation 원격 호출로 채우는데, 트랜잭션 안에서 부르면 원격을 기다리는 내내 DB 커넥션을 쥐어 app 이 느려질 때
 * 풀이 마른다. 조회 저장소는 JdbcClient 라 트랜잭션 없이 읽고, JPA 조회는 저장소 메서드가 제 트랜잭션을 연다.
 */
@Service
public class MyArtworkService {

	private static final int DEFAULT_PAGE = 1;
	private static final int DEFAULT_SIZE = 10;
	private static final int MAX_SIZE = 50;

	private final MyArtworkQuery myArtworkQuery;
	private final ArtworkRatingLookup ratingLookup;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final ArtworkRepository artworkRepository;
	private final ArtworkTagRepository artworkTagRepository;
	private final TagRepository tagRepository;
	private final ArtworkGenerationMetadataRepository metadataRepository;
	private final Clock clock;

	public MyArtworkService(
			MyArtworkQuery myArtworkQuery,
			ArtworkRatingLookup ratingLookup,
			ArtworkImageUrlResolver imageUrlResolver,
			ArtworkRepository artworkRepository,
			ArtworkTagRepository artworkTagRepository,
			TagRepository tagRepository,
			ArtworkGenerationMetadataRepository metadataRepository,
			Clock clock
	) {
		this.myArtworkQuery = myArtworkQuery;
		this.ratingLookup = ratingLookup;
		this.imageUrlResolver = imageUrlResolver;
		this.artworkRepository = artworkRepository;
		this.artworkTagRepository = artworkTagRepository;
		this.tagRepository = tagRepository;
		this.metadataRepository = metadataRepository;
		this.clock = clock;
	}

	public MyArtworkListResponse getWorks(
			long creatorId,
			String tab,
			Integer page,
			Integer size,
			String filter,
			Long styleId
	) {
		String selectedTab = normalize(tab, "submitted");
		int requestedPage = page == null ? DEFAULT_PAGE : page;
		int pageSize = size == null ? DEFAULT_SIZE : size;
		if (requestedPage < 1) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "page는 1 이상이어야 합니다.");
		}
		if (pageSize < 1 || pageSize > MAX_SIZE) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "size는 1부터 50 사이여야 합니다.");
		}
		if (styleId != null && styleId < 1) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "style은 1 이상이어야 합니다.");
		}

		// Studio 출품 여부를 표현하는 상태가 아직 없다. 미완료 업로드를 보관 작품으로 오인하지 않는다.
		if ("archive".equals(selectedTab)) {
			return new MyArtworkListResponse(List.of(), 0L, DEFAULT_PAGE, pageSize);
		}
		if (!"submitted".equals(selectedTab)) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "tab은 submitted 또는 archive만 지원합니다.");
		}

		String selectedFilter = normalize(filter, "all");
		// AI 검수 상태가 아직 저장되지 않으므로 review 필터는 거짓 상태를 만들어내지 않는다.
		if ("review".equals(selectedFilter)) {
			return new MyArtworkListResponse(List.of(), 0L, DEFAULT_PAGE, pageSize);
		}
		MyArtworkQuery.Filter queryFilter = switch (selectedFilter) {
			case "all" -> MyArtworkQuery.Filter.ALL;
			case "ranked" -> MyArtworkQuery.Filter.RANKED;
			case "measuring" -> MyArtworkQuery.Filter.MEASURING;
			case "hidden" -> MyArtworkQuery.Filter.HIDDEN;
			default -> throw new BusinessException(CommonErrorCode.INVALID_REQUEST,
					"filter는 all, ranked, measuring, review, hidden만 지원합니다.");
		};

		// 목록·제목·숨김·화풍은 Artwork 표에서 곧바로 읽고, 숫자만 Evaluation 에 번호로 묻는다(MSA 4단계 🔴 수정)
		List<MyArtworkQuery.Row> rows = myArtworkQuery.findSubmitted(creatorId, styleId);
		Map<Long, ArtworkRatingLookup.Standing> counts = queryFilter == MyArtworkQuery.Filter.RANKED
				|| queryFilter == MyArtworkQuery.Filter.MEASURING
				? ratingLookup.findStandings(rows.stream().map(MyArtworkQuery.Row::artworkId).toList(), List.of())
				: Map.of();
		List<MyArtworkQuery.Row> filtered = rows.stream()
				.filter(row -> switch (queryFilter) {
					case ALL -> true;
					case RANKED -> !row.hidden() && standing(counts, row).rankEligible();
					case MEASURING -> standing(counts, row).measuring();
					case HIDDEN -> row.hidden();
				})
				.toList();
		long total = filtered.size();
		int lastPage = Math.max(DEFAULT_PAGE, (int) Math.ceil((double) total / pageSize));
		int actualPage = Math.min(requestedPage, lastPage);
		int from = Math.min(filtered.size(), Math.multiplyExact(actualPage - 1, pageSize));
		List<MyArtworkQuery.Row> pageRows = filtered.subList(from, Math.min(filtered.size(), from + pageSize));
		List<Long> pageIds = pageRows.stream().map(MyArtworkQuery.Row::artworkId).toList();
		Map<Long, ArtworkRatingLookup.Standing> standings = pageIds.isEmpty()
				? Map.of() : ratingLookup.findStandings(pageIds, pageIds);

		List<MyArtworkResponse> items = pageRows.stream()
				.map(row -> {
					ArtworkRatingLookup.Standing standing = standing(standings, row);
					return new MyArtworkResponse(
							String.valueOf(row.artworkId()),
							row.title(),
							imageUrlResolver.resolve(row.imageObjectKey()),
							row.width(),
							row.height(),
							String.valueOf(row.styleId()),
							"approved",
							standing.rating(),
							Math.toIntExact(standing.matchCount()),
							standing.styleRank(),
							row.hidden(),
							row.createdAt());
				})
				.toList();
		return new MyArtworkListResponse(items, total, actualPage, pageSize);
	}

	private static ArtworkRatingLookup.Standing standing(
			Map<Long, ArtworkRatingLookup.Standing> standings, MyArtworkQuery.Row row) {
		return standings.getOrDefault(row.artworkId(), ArtworkRatingLookup.Standing.NONE);
	}

	/**
	 * 출품한 작품의 메타데이터를 고친다. WRK-08 · WRK-09 · WRK-13
	 *
	 * <p>오류 규칙은 {@link #changeHidden} 과 같게 둔다 — 같은 소유권 판정을 두 경로가 다르게
	 * 말하면 화면이 분기를 두 벌 들고 있어야 한다. 타인 작품은 존재를 숨기고 404,
	 * 활성이 아니면 409 다.
	 *
	 * <p>작품 행을 먼저 비관적으로 잠근다. 태그를 바꾸는 동안 같은 작품에 다른 요청이
	 * 들어오면 남는 태그 집합이 두 요청의 뒤섞임이 된다.
	 */
	@Transactional
	public MyArtworkUpdateResponse updateWork(long creatorId, long artworkId, UpdateMyArtworkRequest request) {
		if (request.isEmpty()) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "고칠 항목이 하나도 없습니다.");
		}
		var artwork = artworkRepository.findOwnedByIdForUpdate(artworkId, creatorId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		if (artwork.getStatus() != ArtworkStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "활성화된 작품만 수정할 수 있습니다.");
		}

		if (request.description() != null) {
			artwork.changeIntentionDescription(request.description());
		}

		List<String> hashtags = applyHashtags(artwork, request.hashtags());
		var metadata = applyPromptDisclosure(artworkId, request);

		return new MyArtworkUpdateResponse(
				String.valueOf(artworkId),
				artwork.getIntentionDescription(),
				hashtags,
				metadata == null ? null : metadata.getPromptVisibility().name().toLowerCase(Locale.ROOT),
				metadata == null || metadata.getPromptPriceRaw() == null
						? null
						: metadata.getPromptPriceRaw().toString());
	}

	/**
	 * Hashtag 링크를 요청한 집합으로 맞춘다.
	 *
	 * <p><b>지우고 다시 넣지 않는다.</b> 그대로 남는 태그까지 지웠다 넣으면 같은 트랜잭션
	 * 안에서 같은 복합키를 다시 쓰게 되고, flush 순서에 따라 유니크 위반이 난다. 빠진 것만
	 * 지우고 새로 생긴 것만 넣는다 — 결과가 같고 덜 위험하다.
	 *
	 * <p>STYLE·SUBJECT·MOOD 링크는 건드리지 않는다. 업로드와 AI 분석이 정한 것이라
	 * 사용자가 태그를 고칠 때 같이 날아가면 안 된다.
	 *
	 * @param requested {@code null} 이면 건드리지 않고 현재 값을 그대로 돌려준다
	 */
	private List<String> applyHashtags(Artwork artwork, List<String> requested) {
		List<ArtworkTag> current = artworkTagRepository.findAllByIdArtworkId(artwork.getId()).stream()
				.filter(link -> link.getTag().getCategory() == TagCategory.HASHTAG)
				.toList();
		if (requested == null) {
			return current.stream().map(link -> link.getTag().getCode()).toList();
		}

		List<Tag> desired = ArtworkMetadataPolicy.resolveHashtags(tagRepository, requested);
		Set<Long> desiredIds = desired.stream().map(Tag::getId).collect(Collectors.toSet());

		Set<Long> kept = new HashSet<>();
		List<ArtworkTag> removed = new ArrayList<>();
		for (ArtworkTag link : current) {
			if (desiredIds.contains(link.getTag().getId())) {
				kept.add(link.getTag().getId());
			} else {
				removed.add(link);
			}
		}
		artworkTagRepository.deleteAll(removed);
		desired.stream()
				.filter(tag -> !kept.contains(tag.getId()))
				.forEach(tag -> artworkTagRepository.save(
						ArtworkTag.assign(artwork, tag, false, TagSource.USER, null)));

		return desired.stream().map(Tag::getCode).toList();
	}

	/**
	 * 프롬프트 공개 범위와 가격을 맞춘다.
	 *
	 * <p>둘 중 하나만 보내도 된다. 범위만 보내면 가격은 지금 값을 이어받고, 가격만 보내면
	 * 범위는 지금 값을 이어받는다. 짝이 안 맞으면
	 * {@code ArtworkMetadataPolicy.promptPrice} 가 막는다 — 판매가 아닌데 가격을 보내거나,
	 * 판매로 올리는데 가격이 없는 경우다.
	 *
	 * @return 수정 여부와 무관하게 현재 생성 정보. 생성 정보가 없으면 {@code null}
	 */
	private ArtworkGenerationMetadata applyPromptDisclosure(long artworkId, UpdateMyArtworkRequest request) {
		var metadata = metadataRepository.findById(artworkId).orElse(null);
		boolean priceGiven = request.promptPriceRaw() != null && !request.promptPriceRaw().isBlank();
		if (request.promptVisibility() == null && !priceGiven) {
			return metadata;
		}
		if (metadata == null) {
			throw new BusinessException(CommonErrorCode.CONFLICT,
					"생성 정보가 없는 작품은 프롬프트 공개 범위를 바꿀 수 없습니다.");
		}

		PromptVisibility visibility = request.promptVisibility() == null
				? metadata.getPromptVisibility()
				: request.promptVisibility();
		String rawPrice;
		if (priceGiven) {
			rawPrice = request.promptPriceRaw();
		} else if (visibility == PromptVisibility.FOR_SALE && metadata.getPromptPriceRaw() != null) {
			// 범위만 보냈다. 이미 정해둔 가격을 이어받는다
			rawPrice = metadata.getPromptPriceRaw().toString();
		} else {
			rawPrice = null;
		}
		metadata.changePromptDisclosure(visibility, ArtworkMetadataPolicy.promptPrice(visibility, rawPrice));
		return metadata;
	}

	@Transactional
	public MyArtworkVisibilityResponse changeHidden(long creatorId, long artworkId, boolean hidden) {
		var artwork = artworkRepository.findOwnedByIdForUpdate(artworkId, creatorId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		try {
			artwork.changeHidden(hidden, OffsetDateTime.now(clock));
		} catch (IllegalStateException exception) {
			throw new BusinessException(CommonErrorCode.CONFLICT, "활성화된 작품만 공개 상태를 변경할 수 있습니다.");
		}
		return new MyArtworkVisibilityResponse(hidden);
	}

	private String normalize(String value, String defaultValue) {
		return value == null || value.isBlank() ? defaultValue : value.trim().toLowerCase(Locale.ROOT);
	}
}
