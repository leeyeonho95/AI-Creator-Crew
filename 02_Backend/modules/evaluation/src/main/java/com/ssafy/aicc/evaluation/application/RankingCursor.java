package com.ssafy.aicc.evaluation.application;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/**
 * 랭킹 cursor. 정렬 키 두 개를 `정렬값:동률키` 형태로 이어 패딩 없는 base64url로 인코딩한다(api.md 3.2).
 * 정렬이 항상 `정렬값 DESC, 동률키 ASC`이므로 이 둘이 위치를 유일하게 정한다.
 *
 * <p>작품 랭킹은 `rating_milli:artwork_id`, 창작자 랭킹은 `score_milli:user_id`다. 점수는 표시용
 * 정수가 아니라 1/1000 단위 원값을 쓴다 — 절단한 값으로는 같은 점수 구간에서 위치가 갈리지 않는다.
 */
public final class RankingCursor {

	private static final String SEPARATOR = ":";

	private RankingCursor() {
	}

	public static String encode(long sortValue, long tieBreaker) {
		String raw = sortValue + SEPARATOR + tieBreaker;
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

	/**
	 * 이 위치 "다음"부터 읽는다. 위치 자체는 앞 페이지의 마지막 항목이다.
	 *
	 * @param sortValue  내림차순 정렬 키. 작품은 `rating_milli`, 창작자는 `score_milli`
	 * @param tieBreaker 오름차순 동률 키. 작품은 `artwork_id`, 창작자는 `user_id`
	 */
	public record Position(long sortValue, long tieBreaker) {
	}
}
