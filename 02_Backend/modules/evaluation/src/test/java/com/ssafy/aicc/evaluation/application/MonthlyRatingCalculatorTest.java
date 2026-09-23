package com.ssafy.aicc.evaluation.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.evaluation.application.MonthlyRatingCalculator.RankedMonthlyArtwork;
import com.ssafy.aicc.evaluation.rating.RatingDisclosure;
import com.ssafy.aicc.evaluation.rating.RatingState;

class MonthlyRatingCalculatorTest {

	private static final long INITIAL = 1_000_000L;

	private final MonthlyRatingCalculator calculator = MonthlyRatingCalculator.v1();

	@Test
	void startsEveryoneAtInitialRating() {
		// 그 달 경기만 넣으므로 누적 기록이 없다. 한 경기만 치른 패자는 초기값에서 내려간다.
		Map<Long, RatingState> states = calculator.replay(List.of(new MonthlyMatch(1L, 2L, 1L)));

		assertThat(states.get(1L).ratingMilli()).isGreaterThan(INITIAL);
		assertThat(states.get(2L).ratingMilli()).isLessThan(INITIAL);
		assertThat(states.get(1L).matchCount()).isEqualTo(1L);
	}

	/**
	 * K 계수가 그 달 안에서 세지는지. 누적 경기 수를 쓰면 이 값이 달라진다.
	 *
	 * <p>20경기째까지는 K 32, 그 다음부터 16 이다. 21번째 경기의 변화량이 그 전보다 작아야 한다.
	 */
	@Test
	void countsMatchesWithinTheMonthOnly() {
		List<MonthlyMatch> matches = new ArrayList<>();
		for (int i = 0; i < 21; i++) {
			matches.add(new MonthlyMatch(1L, 2L, 1L));
		}

		// 20번째까지만 넣었을 때와 21번째까지 넣었을 때의 차이를 본다
		long after20 = calculator.replay(matches.subList(0, 20)).get(1L).ratingMilli();
		long after19 = calculator.replay(matches.subList(0, 19)).get(1L).ratingMilli();
		long after21 = calculator.replay(matches).get(1L).ratingMilli();

		long deltaAt20 = after20 - after19; // 직전 경기 수 19 → K 32
		long deltaAt21 = after21 - after20; // 직전 경기 수 20 → K 16

		assertThat(calculator.replay(matches).get(1L).matchCount()).isEqualTo(21L);
		assertThat(deltaAt21).isLessThan(deltaAt20);
	}

	/**
	 * 경기 수가 모자란 작품은 순위에서 뺀다.
	 *
	 * <p><b>숫자를 여기에 적지 않는다.</b> 전에는 20 을 박아 두고 이름도
	 * {@code dropsWorksBelowTwentyMatches} 였는데, 2026-09-23 에 기준이 10 으로 내려가면서
	 * 이 시험만 옛 규칙을 붙들고 실패했다. 규칙의 정본은 {@link RatingDisclosure} 하나다 —
	 * 여기서는 <b>그 값을 읽어서</b> 경계를 검사한다.
	 */
	@Test
	void dropsWorksBelowTheRankingThreshold() {
		int threshold = RatingDisclosure.RANK_ELIGIBLE_FROM;
		List<MonthlyMatch> matches = new ArrayList<>();
		for (int i = 0; i < threshold; i++) {
			matches.add(new MonthlyMatch(1L, 2L, i % 2 == 0 ? 1L : 2L));
		}
		// 3번은 한 판 모자라게 치르고 전승한다 — 레이팅은 최상위지만 순위에 들면 안 된다
		for (int i = 0; i < threshold - 1; i++) {
			matches.add(new MonthlyMatch(2L, 3L, 3L));
		}

		Map<Long, RatingState> states = calculator.replay(matches);
		List<RankedMonthlyArtwork> ranked = calculator.rank(states);

		assertThat(states.get(3L).matchCount()).isEqualTo(threshold - 1L);
		assertThat(states.get(3L).ratingMilli())
				.as("3번이 레이팅 1위여야 이 테스트가 의미 있다")
				.isGreaterThan(states.get(1L).ratingMilli())
				.isGreaterThan(states.get(2L).ratingMilli());
		assertThat(ranked).extracting(RankedMonthlyArtwork::artworkId).doesNotContain(3L);
	}

	/** 반대쪽 경계. <b>딱 기준만큼</b> 치른 작품은 들어온다 — 한쪽만 재면 규칙이 한 칸 밀려도 모른다. */
	@Test
	void keepsWorksThatExactlyReachTheThreshold() {
		int threshold = RatingDisclosure.RANK_ELIGIBLE_FROM;
		List<MonthlyMatch> matches = new ArrayList<>();
		for (int i = 0; i < threshold; i++) {
			matches.add(new MonthlyMatch(1L, 2L, i % 2 == 0 ? 1L : 2L));
		}

		Map<Long, RatingState> states = calculator.replay(matches);

		assertThat(states.get(1L).matchCount()).isEqualTo((long) threshold);
		assertThat(calculator.rank(states))
				.extracting(RankedMonthlyArtwork::artworkId)
				.contains(1L, 2L);
	}

	@Test
	void sortsByRawMilliThenArtworkId() {
		Map<Long, RatingState> states = Map.of(
				7L, new RatingState(1_211_411L, 30L),
				3L, new RatingState(1_211_004L, 30L),
				9L, new RatingState(1_211_411L, 30L));

		List<RankedMonthlyArtwork> ranked = calculator.rank(states);

		// 정수 점수로 가르면 셋 다 1211 이라 id 순(3,7,9)이 된다. milli 로 갈라야 7·9 가 먼저다.
		assertThat(ranked).extracting(RankedMonthlyArtwork::artworkId).containsExactly(7L, 9L, 3L);
	}

	/**
	 * 체인에 봉인된 9001 시즌과 같은 값이 나오는지.
	 *
	 * <p>{@code 03_Chain/verify} 가 같은 경기 로그로 계산한 결과가 {@code rankingHash} 로 봉인돼
	 * 있다. 아래 여섯은 그 순위의 상위 6위이며 배지를 받은 작품들이다. 이 값이 달라지면 화면과
	 * 체인이 다른 작품에 배지를 준다.
	 *
	 * <p>CSV 가 없으면 건너뛴다. 체인 쪽 저장소를 따로 받은 환경에서도 나머지 테스트는 돌아야 한다.
	 */
	@Test
	void matchesSealedSeason9001() throws IOException {
		Path csv = repoRoot().resolve("03_Chain/verify/fixtures/demo-season-9001.csv");
		assumeThat(Files.exists(csv)).as("시연 시즌 CSV 가 있어야 한다: %s", csv).isTrue();

		List<RankedMonthlyArtwork> ranked = calculator.rankOf(readMatches(csv));

		assertThat(ranked).hasSize(60);
		assertThat(ranked.subList(0, 6))
				.extracting(RankedMonthlyArtwork::artworkId)
				.containsExactly(22L, 0L, 1L, 2L, 8L, 28L);
		assertThat(ranked.get(0).ratingMilli()).isEqualTo(1_211_411L);
		assertThat(ranked.get(5).ratingMilli()).isEqualTo(1_136_276L);
	}

	/** `voted_at ASC, match_id ASC` 로 읽는다 — 체인 검증 도구와 같은 순서여야 한다. */
	private static List<MonthlyMatch> readMatches(Path csv) throws IOException {
		List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
		record Row(long matchId, long workA, long workB, int choice, long votedAt) {
		}

		List<Row> rows = new ArrayList<>();
		for (String line : lines.subList(1, lines.size())) {
			if (line.isBlank()) {
				continue;
			}
			String[] cells = line.split(",");
			rows.add(new Row(
					Long.parseLong(cells[0].trim()),
					Long.parseLong(cells[1].trim()),
					Long.parseLong(cells[2].trim()),
					Integer.parseInt(cells[3].trim()),
					Long.parseLong(cells[4].trim())));
		}
		rows.sort(Comparator.comparingLong(Row::votedAt).thenComparingLong(Row::matchId));

		List<MonthlyMatch> matches = new ArrayList<>(rows.size());
		for (Row row : rows) {
			long winner = row.choice() == 0 ? row.workA() : row.workB();
			matches.add(new MonthlyMatch(row.workA(), row.workB(), winner));
		}
		return matches;
	}

	/** `02_Backend` 와 `03_Chain` 이 나란히 있는 저장소 루트를 찾아 올라간다. */
	private static Path repoRoot() {
		Path dir = Paths.get("").toAbsolutePath();
		while (dir != null && !Files.isDirectory(dir.resolve("03_Chain"))) {
			dir = dir.getParent();
		}
		return dir == null ? Paths.get("").toAbsolutePath() : dir;
	}
}
