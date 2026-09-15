package com.ssafy.aicc.artwork.service;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.repository.ArtworkGalleryRepository;
import com.ssafy.aicc.artwork.repository.ArtworkDetailRepository;
import com.ssafy.aicc.common.api.CursorPageResponse;
import com.ssafy.aicc.artwork.web.dto.GalleryWorkResponse;
import com.ssafy.aicc.artwork.web.dto.WorkDetailResponse;
import com.ssafy.aicc.artwork.web.dto.StyleResponse;
import com.ssafy.aicc.artwork.web.dto.TagSuggestionResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
@Transactional(readOnly = true)
public class ArtworkCatalogService {

	private static final int MAX_SELECTED_HASHTAGS = 10;
	private static final int SUGGESTION_LIMIT = 5;
	private static final int DEFAULT_PAGE_SIZE = 20;
	private static final int MAX_PAGE_SIZE = 100;

	private final TagRepository tagRepository;
	private final ArtworkGalleryRepository artworkGalleryRepository;
	private final ArtworkDetailRepository artworkDetailRepository;
	private final ArtworkImageUrlResolver artworkImageUrlResolver;

	public ArtworkCatalogService(TagRepository tagRepository, ArtworkGalleryRepository artworkGalleryRepository,
			ArtworkDetailRepository artworkDetailRepository,
			ArtworkImageUrlResolver artworkImageUrlResolver) {
		this.tagRepository = tagRepository;
		this.artworkGalleryRepository = artworkGalleryRepository;
		this.artworkDetailRepository = artworkDetailRepository;
		this.artworkImageUrlResolver = artworkImageUrlResolver;
	}

	public WorkDetailResponse getWork(long artworkId, Long viewerId) {
		var row = artworkDetailRepository.findPublicById(artworkId)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.RESOURCE_NOT_FOUND));
		var creator = new WorkDetailResponse.CreatorResponse(
				String.valueOf(row.creatorId()), row.creatorNickname(), null, row.creatorMentor());
		var prompt = switch (row.promptVisibility() == null ? "PRIVATE" : row.promptVisibility()) {
			case "PUBLIC" -> WorkDetailResponse.PromptResponse.publicPrompt(row.prompt(), row.modelName());
			case "FOR_SALE" -> WorkDetailResponse.PromptResponse.forSale(row.promptPriceRaw());
			default -> WorkDetailResponse.PromptResponse.privatePrompt();
		};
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
				null,
				0,
				null,
				null,
				prompt,
				"approved",
				false,
				viewerId != null && viewerId.equals(row.creatorId()),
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
		if (sort != null && !sort.equals("recent")) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "현재는 recent 정렬만 지원합니다.");
		}
		int pageSize = limit == null ? DEFAULT_PAGE_SIZE : limit;
		if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "limit은 1부터 100 사이여야 합니다.");
		}
		List<String> tagCodes = normalizeCodes(tags);
		if (tagCodes.size() > MAX_SELECTED_HASHTAGS) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "태그는 최대 10개까지 선택할 수 있습니다.");
		}
		GalleryCursor decoded = decodeCursor(cursor);
		var rows = artworkGalleryRepository.findNewest(styleId, tagCodes, decoded == null ? null : decoded.createdAt(), decoded == null ? null : decoded.id(), pageSize + 1);
		boolean hasNext = rows.size() > pageSize;
		var pageRows = hasNext ? rows.subList(0, pageSize) : rows;
		String nextCursor = hasNext ? encodeCursor(pageRows.getLast().createdAt(), pageRows.getLast().id()) : null;
		var items = pageRows.stream()
				.map(row -> new GalleryWorkResponse(
						String.valueOf(row.id()),
						row.title(),
						artworkImageUrlResolver.resolve(row.imageObjectKey()),
						row.width(),
						row.height(),
						String.valueOf(row.styleId()),
						new GalleryWorkResponse.CreatorSummaryResponse(
								String.valueOf(row.creatorId()), row.creatorNickname())
				))
				.toList();
		return CursorPageResponse.withTotal(items, nextCursor, hasNext, artworkGalleryRepository.countPublic(styleId, tagCodes));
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
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "cursor 형식이 올바르지 않습니다.");
		}
	}

	private record GalleryCursor(OffsetDateTime createdAt, Long id) { }
}
