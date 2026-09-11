package com.ssafy.aicc.artwork.service;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.artwork.web.dto.StyleResponse;
import com.ssafy.aicc.artwork.web.dto.TagSuggestionResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

@Service
@Transactional(readOnly = true)
public class ArtworkCatalogService {

	private static final int MAX_SELECTED_HASHTAGS = 10;
	private static final int SUGGESTION_LIMIT = 5;

	private final TagRepository tagRepository;

	public ArtworkCatalogService(TagRepository tagRepository) {
		this.tagRepository = tagRepository;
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
}
