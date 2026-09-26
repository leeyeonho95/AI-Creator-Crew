package com.ssafy.aicc.artwork.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Base64;

import org.springframework.data.domain.PageRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.repository.ArtworkGalleryRepository;
import com.ssafy.aicc.artwork.repository.ArtworkDetailRepository;
import com.ssafy.aicc.artwork.repository.GalleryArtworkRow;
import com.ssafy.aicc.common.api.CursorPageResponse;
import com.ssafy.aicc.artwork.web.dto.GalleryWorkResponse;
import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.web.dto.WorkDetailResponse;
import com.ssafy.aicc.artwork.web.dto.StyleResponse;
import com.ssafy.aicc.artwork.web.dto.TagSuggestionResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/*
 * 클래스 전체에 읽기 전용 트랜잭션을 걸지 않는다(3b 마일스톤 🔴). artwork-service 에서는 Rating·열람권·내 출품작을
 * Evaluation 원격 호출로 채우는데, 트랜잭션 안에서 부르면 원격을 기다리는 내내 DB 커넥션을 쥐어 app 이 느려질 때
 * 풀이 마른다. 조회 저장소는 JdbcClient 라 트랜잭션 없이 읽고, JPA 조회는 저장소 메서드가 제 트랜잭션을 연다.
 */
@Service
public class ArtworkCatalogService {



	private static final int MAX_SELECTED_HASHTAGS = 10;
	private static final int SUGGESTION_LIMIT = 5;
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 100;
	private static final String SORT_RECENT = "recent";
	private static final String SORT_RATING = "rating";

	private final TagRepository tagRepository;
	private final ArtworkGalleryRepository artworkGalleryRepository;
	private final ArtworkDetailRepository artworkDetailRepository;
	private final ArtworkImageUrlResolver artworkImageUrlResolver;
	private final ArtworkRatingLookup artworkRatingLookup;
	/** 산 사람에게는 본문을 내려준다. 붙어 있지 않으면 아무도 못 산 것으로 본다 */
	private final ObjectProvider<PromptUnlockLookup> promptUnlockLookupProvider;

	public ArtworkCatalogService(TagRepository tagRepository, ArtworkGalleryRepository artworkGalleryRepository,
			ArtworkDetailRepository artworkDetailRepository,
			ArtworkImageUrlResolver artworkImageUrlResolver,
			ArtworkRatingLookup artworkRatingLookup,
			ObjectProvider<PromptUnlockLookup> promptUnlockLookupProvider) {
		this.tagRepository = tagRepository;
		this.artworkGalleryRepository = artworkGalleryRepository;
		this.artworkDetailRepository = artworkDetailRepository;
		this.artworkImageUrlResolver = artworkImageUrlResolver;
		this.artworkRatingLookup = artworkRatingLookup;
		this.promptUnlockLookupProvider = promptUnlockLookupProvider;
	}

	/** DB 문자열을 enum 으로. 모르는 값은 가장 닫힌 쪽으로 읽는다 — 실수로 새지 않게. */
	private static PromptVisibility visibilityOf(String raw) {
		if (raw == null) {
			return PromptVisibility.PRIVATE;
		}
		try {
			return PromptVisibility.valueOf(raw);
		} catch (IllegalArgumentException exception) {
			return PromptVisibility.PRIVATE;
		}
	}

	/**
	 * 창작자 사진의 화면용 주소. 안 올렸으면 null 이고, 그건 정상이다 — 화면이 닉네임
	 * 첫 글자로 떨어진다.
	 *
	 * <p>프로필 사진도 작품과 <b>같은 비공개 버킷</b>이라 같은 해결기로 푼다
	 * ({@code ProfileImageService} · {@code JdbcArtworkCreatorLookup} 과 같은 판단).
	 */
	private String creatorProfileImage(String objectKey) {
		return objectKey == null || objectKey.isBlank() ? null : artworkImageUrlResolver.resolve(objectKey);
	}

	public WorkDetailResponse getWork(long artworkId, Long viewerId) {
		/* 숨긴 작품은 창작자에게만 보인다. 남에게는 없는 것과 같아야 하므로 403 이 아니라
		   404 다 — 「숨겨둔 작품이 있다」는 사실 자체를 흘리지 않는다 */
		var row = artworkDetailRepository.findViewableById(artworkId, viewerId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		/* **사진 칸에 null 을 박아 두고 있었다.** 프로필에서 사진을 바꿔도 작품 상세의
		   동그라미는 늘 비어 있어서, 사용자에게는 「바꾼 사진이 반영 안 된다」로 보였다.
		   창작자 랭킹(`JdbcArtworkCreatorLookup`)은 진작 같은 열을 읽고 있다. */
		var creator = new WorkDetailResponse.CreatorResponse(
				String.valueOf(row.creatorId()), row.creatorNickname(),
				creatorProfileImage(row.creatorProfileImageKey()), row.creatorMentor());
		boolean mine = viewerId != null && viewerId.equals(row.creatorId());
		/* **주인은 공개 범위와 무관하게 자기 프롬프트를 본다.**
		   공개 범위는 남에게 감추는 규칙이지 주인에게 감추는 규칙이 아니다. 전에는
		   생성물이 PRIVATE 로 만들어지는 탓에 자기가 쓴 것을 자기가 못 봤고, 스튜디오에서
		   만든 그림을 등록하려 하면 확인 화면의 모델·프롬프트 칸이 비어 있었다. */
		var prompt = mine
				? WorkDetailResponse.PromptResponse.forOwner(
						visibilityOf(row.promptVisibility()), row.prompt(), row.modelName(),
						row.promptPriceRaw())
				: switch (row.promptVisibility() == null ? "PRIVATE" : row.promptVisibility()) {
					case "PUBLIC" -> WorkDetailResponse.PromptResponse.publicPrompt(row.prompt(), row.modelName());
					/* **산 사람에게는 본문을 준다.** 전에는 누구에게나 본문 없이 내려줘서,
					   결제가 성공해도 돈만 나가고 프롬프트를 못 봤다(2026-09-23) */
					case "FOR_SALE" -> unlocked(viewerId, row.id())
							? WorkDetailResponse.PromptResponse.publicPrompt(row.prompt(), row.modelName())
							: WorkDetailResponse.PromptResponse.forSale(row.promptPriceRaw());
					default -> WorkDetailResponse.PromptResponse.privatePrompt();
				};
		// 경기가 없으면 행이 없다. 그때는 경기 0회이고 점수·승률·순위가 없다.
		var rating = artworkRatingLookup.findSummary(row.id())
				.orElseGet(() -> new ArtworkRatingLookup.RatingSummary(null, 0L, null, null));
		return new WorkDetailResponse(
				String.valueOf(row.id()),
				row.title(),
				artworkImageUrlResolver.resolve(row.imageObjectKey()),
				null,
				row.width(),
				row.height(),
				creator,
				String.valueOf(row.primaryStyleId()),
				row.subStyleIds(),
				row.hashtags(),
				row.description(),
				rating.rating(),
				Math.toIntExact(rating.matchCount()),
				rating.winRate(),
				rating.styleRank(),
				prompt,
				"approved",
				/* 전에는 `false` 가 박혀 있었다. 쿼리가 숨긴 작품을 아예 안 돌려줬으니
				   그때는 맞는 값이었는데, 창작자에게 숨긴 작품을 열어주기 시작하면
				   거짓이 된다 — 화면이 이 값으로 「숨김」 배지와 버튼 이름을 정하므로,
				   false 로 두면 「다시 보이기」가 「숨김」으로 나오고 눌러도 같은 상태를
				   다시 보내서 아무 일이 없다 */
				row.hidden(),
				mine,
				row.createdAt()
		);
	}

	public String getDownloadUrl(long artworkId) {
		var row = artworkDetailRepository.findPublicDownloadById(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		return artworkImageUrlResolver.resolveDownload(
				row.imageObjectKey(), row.originalFilename(), row.contentType());
	}

	public CursorPageResponse<GalleryWorkResponse> getWorks(Long styleId, String tags, String sort, String cursor, Integer limit) {
		String order = sort == null ? SORT_RECENT : sort;
		if (!order.equals(SORT_RECENT) && !order.equals(SORT_RATING)) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "정렬은 recent 또는 rating만 지원합니다.");
		}
		int pageSize = limit == null ? DEFAULT_PAGE_SIZE : limit;
		if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "limit은 1부터 100 사이여야 합니다.");
		}
		List<String> tagCodes = normalizeCodes(tags);
		if (tagCodes.size() > MAX_SELECTED_HASHTAGS) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "태그는 최대 10개까지 선택할 수 있습니다.");
		}
		if (order.equals(SORT_RATING)) {
			return topRated(styleId, tagCodes, cursor, pageSize);
		}
		GalleryCursor decoded = decodeCursor(cursor);
		var rows = artworkGalleryRepository.findNewest(styleId, tagCodes, decoded == null ? null : decoded.createdAt(), decoded == null ? null : decoded.id(), pageSize + 1);
		boolean hasNext = rows.size() > pageSize;
		var pageRows = hasNext ? rows.subList(0, pageSize) : rows;
		String nextCursor = hasNext ? encodeCursor(pageRows.getLast().createdAt(), pageRows.getLast().id()) : null;
		var items = pageRows.stream().map(this::toGalleryWork).toList();
		return CursorPageResponse.withTotal(items, nextCursor, hasNext, artworkGalleryRepository.countPublic(styleId, tagCodes));
	}

	/**
	 * Rating 내림차순 목록. 순서와 cursor는 평가 모듈이 정하고(`ArtworkRatingLookup`) 여기서는 작품 정보를
	 * 채운다. 갤러리가 Rating 공개 기준을 따로 갖지 않게 하려는 것이다.
	 *
	 * <p>경기 20회 미만 작품은 들어오지 않는다. 근거는 두 가지다. 10회 미만은 점수를 공개하지 않는데
	 * 순서에 넣으면 위치만으로 상대적 Rating이 드러나 RTG-02를 우회한다. 10~19회는 점수가 이미 공개되므로
	 * RTG-02와는 무관하고, `/api/rankings/works`와 같은 집합을 보여 두 화면의 순위가 갈리지 않게 하려는
	 * 것이다(RTG-04).
	 */
	private CursorPageResponse<GalleryWorkResponse> topRated(
			Long styleId, List<String> tagCodes, String cursor, int pageSize) {
		var page = artworkRatingLookup.findRankEligible(styleId, tagCodes, cursor, pageSize);
		var rows = artworkGalleryRepository.findPublicByIds(page.artworkIds());
		Map<Long, GalleryArtworkRow> byId = new HashMap<>(rows.size());
		for (var row : rows) {
			byId.put(row.id(), row);
		}
		// 평가 쪽이 준 순서를 지킨다. 조회 사이에 숨겨진 작품은 빠진다.
		List<GalleryWorkResponse> items = new ArrayList<>(page.artworkIds().size());
		for (Long artworkId : page.artworkIds()) {
			GalleryArtworkRow row = byId.get(artworkId);
			if (row != null) {
				items.add(toGalleryWork(row));
			}
		}
		return CursorPageResponse.withTotal(items, page.nextCursor(), page.hasNext(), page.total());
	}

	private GalleryWorkResponse toGalleryWork(GalleryArtworkRow row) {
		return new GalleryWorkResponse(
				String.valueOf(row.id()),
				row.title(),
				artworkImageUrlResolver.resolve(row.imageObjectKey()),
				row.width(),
				row.height(),
				String.valueOf(row.styleId()),
				new GalleryWorkResponse.CreatorSummaryResponse(
						String.valueOf(row.creatorId()), row.creatorNickname()));
	}

	public List<StyleResponse> getStyles() {
		return tagRepository.findStyleCatalog().stream()
				.map(StyleResponse::from)
				.toList();
	}

	public List<TagSuggestionResponse> suggestTags(String withTags) {
		List<String> selectedCodes = normalizeCodes(withTags);
		if (selectedCodes.size() > MAX_SELECTED_HASHTAGS) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "태그는 최대 10개까지 선택할 수 있습니다.");
		}

		var limit = PageRequest.of(0, SUGGESTION_LIMIT);
		var suggestions = selectedCodes.isEmpty()
				? tagRepository.findPopularHashtags(limit)
				: tagRepository.findCoOccurringHashtags(selectedCodes, selectedCodes.size(), limit);

		return suggestions.stream()
				.map(TagSuggestionResponse::from)
				.toList();
	}

	private List<String> normalizeCodes(String withTags) {
		if (withTags == null || withTags.isBlank()) {
			return List.of();
		}

		LinkedHashSet<String> normalized = new LinkedHashSet<>();
		Arrays.stream(withTags.split(",", -1))
				.map(String::trim)
				.map(tag -> tag.startsWith("#") ? tag.substring(1) : tag)
				.map(tag -> tag.replaceAll("\\s+", ""))
				.map(tag -> tag.toLowerCase(Locale.ROOT))
				.forEach(tag -> {
					if (tag.isBlank()) {
						throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "빈 태그는 조회할 수 없습니다.");
					}
					normalized.add(tag);
				});
		return List.copyOf(normalized);
	}

	private String encodeCursor(OffsetDateTime createdAt, Long id) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString((createdAt.toInstant() + "|" + id).getBytes(StandardCharsets.UTF_8));
	}

	private GalleryCursor decodeCursor(String cursor) {
		if (cursor == null || cursor.isBlank()) return null;
		try {
			String[] values = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8).split("\\|", -1);
			if (values.length != 2) throw new IllegalArgumentException();
			return new GalleryCursor(OffsetDateTime.parse(values[0]), Long.parseLong(values[1]));
		// OffsetDateTime.parse는 DateTimeParseException을 던진다. IllegalArgumentException이 아니므로
		// 함께 잡지 않으면 전역 처리기의 catch-all로 흘러 500이 된다.
		} catch (IllegalArgumentException | DateTimeException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "cursor 형식이 올바르지 않습니다.");
		}
	}

	private record GalleryCursor(OffsetDateTime createdAt, Long id) { }

	/** 열람권을 샀나. 조회가 붙어 있지 않으면 <b>안 산 것으로 본다</b> */
	private boolean unlocked(Long viewerId, long artworkId) {
		if (viewerId == null) {
			return false;
		}
		PromptUnlockLookup lookup = promptUnlockLookupProvider.getIfAvailable();
		return lookup != null && lookup.unlocked(viewerId, artworkId);
	}
}
