package com.ssafy.aicc.artwork.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.web.dto.MyArtworkListResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkResponse;
import com.ssafy.aicc.artwork.web.dto.MyArtworkVisibilityResponse;
import com.ssafy.aicc.artwork.repository.ArtworkRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
@Transactional(readOnly = true)
public class MyArtworkService {

	private static final int DEFAULT_PAGE = 1;
	private static final int DEFAULT_SIZE = 10;
	private static final int MAX_SIZE = 50;

	private final MyArtworkQuery myArtworkQuery;
	private final ArtworkImageUrlResolver imageUrlResolver;
	private final ArtworkRepository artworkRepository;
	private final Clock clock;

	public MyArtworkService(
			MyArtworkQuery myArtworkQuery,
			ArtworkImageUrlResolver imageUrlResolver,
			ArtworkRepository artworkRepository,
			Clock clock
	) {
		this.myArtworkQuery = myArtworkQuery;
		this.imageUrlResolver = imageUrlResolver;
		this.artworkRepository = artworkRepository;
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

		MyArtworkQuery.Page first = myArtworkQuery.findSubmitted(
				creatorId, styleId, queryFilter, Math.multiplyExact(requestedPage - 1, pageSize), pageSize);
		int lastPage = Math.max(DEFAULT_PAGE, (int) Math.ceil((double) first.total() / pageSize));
		int actualPage = Math.min(requestedPage, lastPage);
		MyArtworkQuery.Page result = actualPage == requestedPage
				? first
				: myArtworkQuery.findSubmitted(
						creatorId, styleId, queryFilter, Math.multiplyExact(actualPage - 1, pageSize), pageSize);

		List<MyArtworkResponse> items = result.rows().stream()
				.map(row -> new MyArtworkResponse(
						String.valueOf(row.artworkId()),
						imageUrlResolver.resolve(row.imageObjectKey()),
						row.width(),
						row.height(),
						String.valueOf(row.styleId()),
						"approved",
						row.rating(),
						Math.toIntExact(row.matchCount()),
						row.styleRank(),
						row.hidden(),
						row.createdAt()))
				.toList();
		return new MyArtworkListResponse(items, result.total(), actualPage, pageSize);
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
