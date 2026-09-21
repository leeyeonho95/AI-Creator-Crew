package com.ssafy.aicc.evaluation.dto;

import java.util.List;
import java.util.Objects;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 월별 랭킹 페이지의 HTTP 표현. 공통 `CursorPageResponse`에 집계 월과 진행 여부를 더한 모양이다.
 *
 * <p>프론트 계약은 `MonthlyRankPageSchema = pageOf(MonthlyRankRowSchema).extend(monthlyMeta)`이며
 * 필드 이름이 그대로 맞아야 한다.
 *
 * <p>`ongoing`을 내리는 이유는 끝나지 않은 달의 순위로 자격을 말하면 내일 바뀌기 때문이다.
 * 배지는 시즌이 봉인될 때 확정된다.
 *
 * <p>{@code entered}와 {@code total}은 다른 수다. 달 초에는 겨룬 작품은 많은데 20경기를 채운
 * 작품이 없을 수 있고, 그때 「이번 달에 겨룬 작품이 없습니다」가 뜨면 고장으로 보인다.
 *
 * @param month   집계 월. {@code YYYY-MM}
 * @param entered 그 달에 한 번이라도 겨룬 작품 수
 * @param total   그중 20경기를 채운 수. 곧 랭킹 대상 수다
 */
public record MonthlyRankPageResponse<T>(
		String month,
		boolean ongoing,
		long entered,
		List<T> items,
		String nextCursor,
		boolean hasNext,
		@JsonInclude(JsonInclude.Include.NON_NULL) Long total
) {

	public MonthlyRankPageResponse {
		items = List.copyOf(Objects.requireNonNull(items));
		if (hasNext && (nextCursor == null || nextCursor.isBlank())) {
			throw new IllegalArgumentException("nextCursor is required when hasNext is true");
		}
		if (!hasNext && nextCursor != null) {
			throw new IllegalArgumentException("nextCursor must be null when hasNext is false");
		}
	}

	public static <T> MonthlyRankPageResponse<T> of(
			String month, boolean ongoing, long entered,
			List<T> items, String nextCursor, boolean hasNext, long total) {
		return new MonthlyRankPageResponse<>(month, ongoing, entered, items, nextCursor, hasNext, total);
	}
}
