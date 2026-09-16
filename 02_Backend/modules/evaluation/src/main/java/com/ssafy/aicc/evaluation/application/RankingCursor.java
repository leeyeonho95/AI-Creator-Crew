package com.ssafy.aicc.evaluation.application;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 작품 랭킹의 cursor. 정렬 키 `rating_milli:artwork_id`를 패딩 없는 base64url로 인코딩한다(api.md 3.2).
 * 정렬이 `rating_milli DESC, artwork_id ASC`이므로 이 두 값이 위치를 유일하게 정한다.
 */
public final class RankingCursor {

	private static final String SEPARATOR = ":";

	private RankingCursor() {
	}

	public static String encode(long ratingMilli, long artworkId) {
		String raw = ratingMilli + SEPARATOR + artworkId;
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	/** 비어 있으면 첫 페이지라는 뜻으로 null을 돌려준다. 형식이 깨졌으면 {@code INVALID_REQUEST}다. */
	public static Position decode(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			String[] values = raw.split(SEPARATOR, -1);
			if (values.length != 2) {
				throw new IllegalArgumentException("cursor must hold two values");
			}
			return new Position(Long.parseLong(values[0]), Long.parseLong(values[1]));
		} catch (IllegalArgumentException exception) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST, "cursor 형식이 올바르지 않습니다.");
		}
	}

	/** 이 위치 "다음"부터 읽는다. 위치 자체는 앞 페이지의 마지막 항목이다. */
	public record Position(long ratingMilli, long artworkId) {
	}
}
