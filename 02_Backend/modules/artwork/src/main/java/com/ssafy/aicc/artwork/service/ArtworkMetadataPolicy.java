package com.ssafy.aicc.artwork.service;

import java.math.BigInteger;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

import com.ssafy.aicc.artwork.domain.PromptVisibility;
import com.ssafy.aicc.artwork.domain.Tag;
import com.ssafy.aicc.artwork.domain.TagCategory;
import com.ssafy.aicc.artwork.repository.TagRepository;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 작품 메타데이터의 공통 규칙. 업로드와 수정이 같이 쓴다.
 *
 * <p><b>Hashtag 정규화가 두 곳에서 갈리면 검색이 조용히 깨진다.</b> 갤러리 검색은
 * {@code tags.code} 를 그대로 비교하므로(`ArtworkGalleryRepository`), 업로드는 {@code 새벽}
 * 으로 적고 수정은 {@code 새벽 } 으로 적으면 같은 태그가 두 행이 되고 둘 중 하나만 걸린다.
 * 그래서 정규화와 가격 규칙을 여기 한 벌만 둔다.
 */
final class ArtworkMetadataPolicy {

	/** WRK-08. 검색 전용이라 도배해도 이득이 없게 상한을 둔다 */
	static final int MAX_HASHTAGS = 10;

	private ArtworkMetadataPolicy() {
	}

	/**
	 * Hashtag 문자열을 Tag 행으로 옮긴다. 없는 코드는 그 자리에서 만든다.
	 *
	 * <p>순서를 지킨다({@link LinkedHashSet}) — 사용자가 적은 순서가 화면에 그대로 나온다.
	 */
	static List<Tag> resolveHashtags(TagRepository tagRepository, List<String> values) {
		if (values.size() > MAX_HASHTAGS) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST,
					"Hashtag는 최대 " + MAX_HASHTAGS + "개까지 지정할 수 있습니다.");
		}
		LinkedHashSet<String> codes = new LinkedHashSet<>();
		values.stream().map(ArtworkMetadataPolicy::normalizeHashtag).forEach(codes::add);
		if (codes.size() != values.size()) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "Hashtag는 중복될 수 없습니다.");
		}
		return codes.stream()
				.map(code -> tagRepository.findByCategoryAndCode(TagCategory.HASHTAG, code)
						.orElseGet(() -> tagRepository.save(Tag.create(TagCategory.HASHTAG, code, code))))
				.toList();
	}

	static String normalizeHashtag(String value) {
		String code = value.trim();
		if (code.startsWith("#")) code = code.substring(1);
		code = code.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
		if (code.isBlank() || code.contains(",") || code.contains(".")) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "Hashtag 형식이 올바르지 않습니다.");
		}
		return code;
	}

	/**
	 * 공개 범위와 가격의 짝을 검사하고 저장할 값을 돌려준다.
	 *
	 * <p>판매가 아니면 가격은 {@code null} 이어야 한다 — 남겨두면 나중에 판매로 올렸을 때
	 * 사용자가 정한 적 없는 값으로 팔린다.
	 */
	static BigInteger promptPrice(PromptVisibility visibility, String rawPrice) {
		if (visibility != PromptVisibility.FOR_SALE) {
			if (rawPrice != null && !rawPrice.isBlank()) {
				throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "판매 Prompt가 아니면 가격을 지정할 수 없습니다.");
			}
			return null;
		}
		try {
			BigInteger price = new BigInteger(rawPrice == null ? "" : rawPrice);
			if (price.signum() <= 0) throw new NumberFormatException();
			return price;
		} catch (NumberFormatException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "판매 Prompt 가격은 양의 정수여야 합니다.");
		}
	}
}
