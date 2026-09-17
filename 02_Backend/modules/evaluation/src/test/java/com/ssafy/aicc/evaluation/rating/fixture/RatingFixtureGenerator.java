package com.ssafy.aicc.evaluation.rating.fixture;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.ssafy.aicc.evaluation.rating.EloParameters;
import com.ssafy.aicc.evaluation.rating.ExpectedScoreTable;
import com.ssafy.aicc.evaluation.rating.IntegerEloCalculator;
import com.ssafy.aicc.evaluation.rating.MatchOutcome;
import com.ssafy.aicc.evaluation.rating.RatingState;

/**
 * 룩업테이블 CSV와 골든 픽스처를 생성하는 도구. 테스트가 아니며 CI에서 실행되지 않는다.
 *
 * <p>사용: {@code java -cp <test;main;resources> ...RatingFixtureGenerator <main/resources> <test/resources>}
 *
 * <p>테이블은 {@code round(1e6 / (1 + 10^(d/400)))}로 한 번 만들어 커밋하고, 이후에는 파일이 정본이다.
 * Blockchain 담당의 참조 테이블을 받으면 이 생성기 대신 그 파일로 교체하고 {@link EloParameters#V1}의
 * 해시를 갱신한다(결정 D16 참고). 골든 픽스처의 기대값은 Java 구현으로 만들었으므로, JS 참조 구현을
 * 받은 뒤 교차 검증해 불일치가 있으면 Java를 고친다.
 */
public final class RatingFixtureGenerator {

	static final long SEED = 20260915L;
	static final int WORK_COUNT = 40;
	static final int MATCH_COUNT = 1_000;

	private RatingFixtureGenerator() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length != 2) {
			System.err.println("usage: RatingFixtureGenerator <main-resources-dir> <test-resources-dir>");
			System.exit(2);
		}
		Path mainResources = Path.of(args[0]);
		Path testResources = Path.of(args[1]);

		ExpectedScoreTable table = writeTable(mainResources.resolve(ExpectedScoreTable.V1_RESOURCE));
		System.out.println("expected score table sha256 = " + table.sha256());

		EloParameters parameters = EloParameters.V1.withExpectedScoreTableSha256(table.sha256());
		IntegerEloCalculator calculator = new IntegerEloCalculator(parameters, table);

		List<long[]> matches = generateMatches();
		writeMatches(testResources.resolve(GoldenFixture.MATCHES_RESOURCE), matches);
		writeExpected(testResources.resolve(GoldenFixture.EXPECTED_RESOURCE), replay(calculator, matches));
		System.out.println("golden fixture written: " + matches.size() + " matches over " + WORK_COUNT + " works");
	}

	static ExpectedScoreTable writeTable(Path target) throws IOException {
		int max = EloParameters.V1.maxDiffPoints();
		long[] values = new long[max * 2 + 1];
		StringBuilder csv = new StringBuilder("diff_points,expected_ppm\n");
		for (int diff = -max; diff <= max; diff++) {
			double expected = 1.0d / (1.0d + Math.pow(10.0d, diff / 400.0d));
			long ppm = Math.round(expected * ExpectedScoreTable.SCALE_PPM);
			values[diff + max] = ppm;
			csv.append(diff).append(',').append(ppm).append('\n');
		}
		Files.createDirectories(target.getParent());
		Files.writeString(target, csv.toString(), StandardCharsets.UTF_8);
		return ExpectedScoreTable.of(values, max);
	}

	/** 작품마다 숨은 실력을 두고 실력 차에 비례한 확률로 승자를 뽑는다. 상위권과 신규 작품이 섞이게 한다. */
	static List<long[]> generateMatches() {
		Random random = new Random(SEED);
		double[] strength = new double[WORK_COUNT + 1];
		for (int work = 1; work <= WORK_COUNT; work++) {
			strength[work] = 1000.0d + random.nextGaussian() * 250.0d;
		}
		List<long[]> matches = new ArrayList<>(MATCH_COUNT);
		for (int seq = 1; seq <= MATCH_COUNT; seq++) {
			int a = 1 + random.nextInt(WORK_COUNT);
			int b = 1 + random.nextInt(WORK_COUNT - 1);
			if (b >= a) {
				b++;
			}
			double probabilityA = 1.0d / (1.0d + Math.pow(10.0d, (strength[b] - strength[a]) / 400.0d));
			boolean aWins = random.nextDouble() < probabilityA;
			matches.add(new long[] {seq, aWins ? a : b, aWins ? b : a});
		}
		return matches;
	}

	static Map<Long, RatingState> replay(IntegerEloCalculator calculator, List<long[]> matches) {
		Map<Long, RatingState> states = new HashMap<>();
		Map<Long, long[]> record = new HashMap<>();
		for (long[] match : matches) {
			long winnerId = match[1];
			long loserId = match[2];
			RatingState winner = states.getOrDefault(winnerId, new RatingState(calculator.initialRatingMilli(), 0));
			RatingState loser = states.getOrDefault(loserId, new RatingState(calculator.initialRatingMilli(), 0));
			MatchOutcome outcome = calculator.apply(winner, loser);
			states.put(winnerId, outcome.winner().after());
			states.put(loserId, outcome.loser().after());
			record.computeIfAbsent(winnerId, id -> new long[2])[0]++;
			record.computeIfAbsent(loserId, id -> new long[2])[1]++;
		}
		WINS_LOSSES.clear();
		WINS_LOSSES.putAll(record);
		return states;
	}

	private static final Map<Long, long[]> WINS_LOSSES = new HashMap<>();

	private static void writeMatches(Path target, List<long[]> matches) throws IOException {
		StringBuilder csv = new StringBuilder("seq,winner_id,loser_id\n");
		for (long[] match : matches) {
			csv.append(match[0]).append(',').append(match[1]).append(',').append(match[2]).append('\n');
		}
		Files.createDirectories(target.getParent());
		Files.writeString(target, csv.toString(), StandardCharsets.UTF_8);
	}

	private static void writeExpected(Path target, Map<Long, RatingState> states) throws IOException {
		StringBuilder csv = new StringBuilder("work_id,rating_milli,match_count,wins,losses\n");
		for (long work = 1; work <= WORK_COUNT; work++) {
			RatingState state = states.get(work);
			if (state == null) {
				continue;
			}
			long[] wl = WINS_LOSSES.getOrDefault(work, new long[2]);
			csv.append(work).append(',').append(state.ratingMilli()).append(',').append(state.matchCount())
					.append(',').append(wl[0]).append(',').append(wl[1]).append('\n');
		}
		Files.createDirectories(target.getParent());
		Files.writeString(target, csv.toString(), StandardCharsets.UTF_8);
	}
}
