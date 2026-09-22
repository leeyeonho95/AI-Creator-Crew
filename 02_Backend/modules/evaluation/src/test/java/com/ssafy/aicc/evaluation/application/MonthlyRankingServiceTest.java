package com.ssafy.aicc.evaluation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Collection;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.evaluation.application.ArtworkCreatorLookup.ArtworkCreator;

class MonthlyRankingServiceTest {

	private static final long STYLE = 1L;

	/**
	 * 1~10번 작품이 서로 20경기씩 치르게 만든다. 승자를 작품 번호가 작은 쪽으로 몰아 순위가
	 * 번호순이 되게 한다 — 페이지를 잘라도 기대값을 눈으로 확인할 수 있다.
	 */
	private static List<MonthlyMatch> tenWorks() {
		List<MonthlyMatch> matches = new ArrayList<>();
		for (long a = 1; a <= 10; a++) {
			for (long b = a + 1; b <= 10; b++) {
				for (int i = 0; i < 5; i++) {
					matches.add(new MonthlyMatch(a, b, a)); // 번호가 작을수록 강하다
				}
			}
		}
		return matches;
	}

	private MonthlyRankingService serviceOf(List<MonthlyMatch> matches) {
		return new MonthlyRankingService(
				(styleTagId, from, to) -> matches,
				new StubSummaryLookup(),
				new StubCreatorLookup(),
				new StubStyleCatalog(true));
	}

	@Test
	void pagesThroughWithCursorWithoutGapsOrRepeats() {
		MonthlyRankingService service = serviceOf(tenWorks());

		MonthlyRankingPage<RankedMonthlyWork> first = service.works(STYLE, "2026-06", null, 4);
		assertThat(first.items()).extracting(RankedMonthlyWork::artworkId).containsExactly(1L, 2L, 3L, 4L);
		assertThat(first.items()).extracting(RankedMonthlyWork::rank).containsExactly(1L, 2L, 3L, 4L);
		assertThat(first.hasNext()).isTrue();
		assertThat(first.total()).isEqualTo(10);

		MonthlyRankingPage<RankedMonthlyWork> second =
				service.works(STYLE, "2026-06", first.nextCursor(), 4);
		assertThat(second.items()).extracting(RankedMonthlyWork::artworkId).containsExactly(5L, 6L, 7L, 8L);
		assertThat(second.items()).extracting(RankedMonthlyWork::rank).containsExactly(5L, 6L, 7L, 8L);

		MonthlyRankingPage<RankedMonthlyWork> third =
				service.works(STYLE, "2026-06", second.nextCursor(), 4);
		assertThat(third.items()).extracting(RankedMonthlyWork::artworkId).containsExactly(9L, 10L);
		assertThat(third.hasNext()).isFalse();
		assertThat(third.nextCursor()).isNull();
	}

	/**
	 * entered 와 total 이 갈리는가. 빈 화면 문구가 여기에 걸린다.
	 *
	 * <p>달 초에는 「겨룬 작품은 있는데 20경기를 채운 게 없는」 상태가 된다. total 만 보면
	 * 「아무도 안 겨뤘다」와 구분이 안 되고, 그때 고장으로 보인다. (가상용님 요청, 2026-09-21)
	 */
	@Test
	void separatesEnteredFromRankEligible() {
		// 작품 6개가 5경기씩만 돈다 — 겨루긴 했는데 아무도 20경기를 못 채웠다
		List<MonthlyMatch> early = new ArrayList<>();
		for (long a = 1; a <= 5; a += 2) {
			for (int i = 0; i < 5; i++) {
				early.add(new MonthlyMatch(a, a + 1, a));
			}
		}
		MonthlyRankingPage<RankedMonthlyWork> page = serviceOf(early).works(STYLE, "2026-06", null, 20);

		assertThat(page.entered()).isEqualTo(6);
		assertThat(page.total()).isZero();
		assertThat(page.items()).isEmpty();
	}

	/** 아무도 안 겨뤘으면 둘 다 0 이다. 위와 다른 화면 문구가 나가야 하는 상태다. */
	@Test
	void reportsZeroEnteredWhenNobodyPlayed() {
		MonthlyRankingPage<RankedMonthlyWork> page = serviceOf(List.of()).works(STYLE, "2026-06", null, 20);

		assertThat(page.entered()).isZero();
		assertThat(page.total()).isZero();
	}

	@Test
	void countsEnteredIncludingWorksBelowThreshold() {
		List<MonthlyMatch> matches = new ArrayList<>(tenWorks());
		// 11·12번이 3경기만 치른다 — 순위에는 못 들지만 겨루기는 했다
		for (int i = 0; i < 3; i++) {
			matches.add(new MonthlyMatch(11L, 12L, 11L));
		}
		MonthlyRankingPage<RankedMonthlyWork> page = serviceOf(matches).works(STYLE, "2026-06", null, 20);

		assertThat(page.entered()).isEqualTo(12);
		assertThat(page.total()).isEqualTo(10);
	}

	@Test
	void reportsMonthAndOngoing() {
		MonthlyRankingService service = serviceOf(tenWorks());

		MonthlyRankingPage<RankedMonthlyWork> past = service.works(STYLE, "2026-06", null, 20);
		assertThat(past.month()).isEqualTo("2026-06");
		assertThat(past.ongoing()).isFalse();

		String thisMonth = YearMonth.now(MonthlyRankingService.ZONE).toString();
		assertThat(service.works(STYLE, thisMonth, null, 20).ongoing()).isTrue();
	}

	/** month 를 안 주면 이번 달이다. */
	@Test
	void defaultsToCurrentMonth() {
		MonthlyRankingPage<RankedMonthlyWork> page = serviceOf(tenWorks()).works(STYLE, null, null, 20);

		assertThat(page.month()).isEqualTo(YearMonth.now(MonthlyRankingService.ZONE).toString());
	}

	/** KST 달 경계로 읽어야 한다. 6월이면 5/31 15:00 UTC 부터 6/30 15:00 UTC 까지다. */
	@Test
	void readsKstMonthBoundaries() {
		List<Instant> captured = new ArrayList<>();
		MonthlyRankingService service = new MonthlyRankingService(
				(styleTagId, from, to) -> {
					captured.add(from);
					captured.add(to);
					return List.of();
				},
				new StubSummaryLookup(),
				new StubCreatorLookup(),
				new StubStyleCatalog(true));

		service.works(STYLE, "2026-06", null, 20);

		assertThat(captured.get(0)).isEqualTo(Instant.parse("2026-05-31T15:00:00Z"));
		assertThat(captured.get(1)).isEqualTo(Instant.parse("2026-06-30T15:00:00Z"));
	}

	@Test
	void countsVotesAsDisplayMetricOnly() {
		// 1번이 2번을 20번 이긴다. 표는 20 대 0 이지만 둘 다 20경기라 순위에는 둘 다 오른다.
		List<MonthlyMatch> matches = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			matches.add(new MonthlyMatch(1L, 2L, 1L));
		}
		MonthlyRankingPage<RankedMonthlyWork> page = serviceOf(matches).works(STYLE, "2026-06", null, 20);

		assertThat(page.items()).extracting(RankedMonthlyWork::artworkId).containsExactly(1L, 2L);
		assertThat(page.items()).extracting(RankedMonthlyWork::votes).containsExactly(20L, 0L);
		assertThat(page.items()).extracting(RankedMonthlyWork::matches).containsExactly(20L, 20L);
	}

	@Test
	void rejectsBadMonthAndLimit() {
		MonthlyRankingService service = serviceOf(tenWorks());

		assertThatThrownBy(() -> service.works(STYLE, "2026-6", null, 20))
				.isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.works(STYLE, "2026-06", null, 0))
				.isInstanceOf(BusinessException.class);
		assertThatThrownBy(() -> service.works(STYLE, "2026-06", null, 51))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	void rejectsUnknownStyle() {
		MonthlyRankingService service = new MonthlyRankingService(
				(styleTagId, from, to) -> List.of(),
				new StubSummaryLookup(),
				new StubCreatorLookup(),
				new StubStyleCatalog(false));

		assertThatThrownBy(() -> service.works(STYLE, "2026-06", null, 20))
				.isInstanceOf(BusinessException.class);
	}

	/** 작품마다 창작자를 하나씩 지어낸다. 작품 id 를 100 으로 나눈 몫이 창작자다. */
	private static final class StubCreatorLookup implements ArtworkCreatorLookup {

		@Override
		public Map<Long, ArtworkCreator> findCreators(Collection<Long> artworkIds) {
			Map<Long, ArtworkCreator> map = new HashMap<>();
			for (Long id : artworkIds) {
				map.put(id, new ArtworkCreator(id, 100L + id, "작가" + id, false, true));
			}
			return map;
		}
	}

	/** 스타일 존재 여부만 답하는 스텁. StyleCatalog 는 메서드가 둘이라 람다로 못 만든다. */
	private record StubStyleCatalog(boolean active) implements StyleCatalog {

		@Override
		public List<Style> activeStyles() {
			return List.of(new Style(STYLE, "STYLE_1", "사실적"));
		}

		@Override
		public boolean isActiveStyle(long styleTagId) {
			return active;
		}
	}

	/** 작품 요약을 지어내는 스텁. 조회되지 않는 작품은 목록에서 빠지는데 여기서는 전부 돌려준다. */
	private static final class StubSummaryLookup implements ArtworkSummaryLookup {

		@Override
		public Map<Long, ArtworkSummary> findByIds(Collection<Long> artworkIds) {
			Map<Long, ArtworkSummary> summaries = new HashMap<>();
			for (Long id : artworkIds) {
				summaries.put(id, new ArtworkSummary(
						id,
						// 랭킹은 격자라 thumbUrl 을 쓴다. mediumUrl 과 섞이지 않게 값을 가른다.
						"https://example.test/thumb/" + id + ".webp",
						"https://example.test/medium/" + id + ".webp",
						800, 600, STYLE,
						100L + id, "작가" + id, false));
			}
			return summaries;
		}
	}
}
