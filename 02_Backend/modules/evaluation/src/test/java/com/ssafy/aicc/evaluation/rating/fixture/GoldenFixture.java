package com.ssafy.aicc.evaluation.rating.fixture;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 골든 픽스처 파일 위치와 파서. 입력은 경기 목록, 기대값은 재계산 후 작품별 최종 상태다.
 */
public final class GoldenFixture {

	public static final String MATCHES_RESOURCE = "rating/golden/matches-v1.csv";
	public static final String EXPECTED_RESOURCE = "rating/golden/expected-v1.csv";

	/** seq 오름차순의 (winnerId, loserId). */
	public record Match(long seq, long winnerId, long loserId) {
	}

	public record Expected(long ratingMilli, long matchCount, long wins, long losses) {
	}

	private GoldenFixture() {
	}

	public static List<Match> loadMatches() {
		List<Match> matches = new ArrayList<>();
		for (String[] row : rows(MATCHES_RESOURCE, "seq,winner_id,loser_id")) {
			matches.add(new Match(Long.parseLong(row[0]), Long.parseLong(row[1]), Long.parseLong(row[2])));
		}
		return matches;
	}

	public static Map<Long, Expected> loadExpected() {
		Map<Long, Expected> expected = new LinkedHashMap<>();
		for (String[] row : rows(EXPECTED_RESOURCE, "work_id,rating_milli,match_count,wins,losses")) {
			expected.put(Long.parseLong(row[0]), new Expected(
					Long.parseLong(row[1]), Long.parseLong(row[2]), Long.parseLong(row[3]), Long.parseLong(row[4])));
		}
		return expected;
	}

	private static List<String[]> rows(String resource, String expectedHeader) {
		InputStream stream = GoldenFixture.class.getClassLoader().getResourceAsStream(resource);
		if (stream == null) {
			throw new IllegalStateException("Golden fixture not found: " + resource
					+ ". Run RatingFixtureGenerator to create it.");
		}
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
			String header = reader.readLine();
			if (header == null || !header.trim().equals(expectedHeader)) {
				throw new IllegalStateException("Unexpected fixture header in " + resource + ": " + header);
			}
			List<String[]> rows = new ArrayList<>();
			String line;
			while ((line = reader.readLine()) != null) {
				String trimmed = line.trim();
				if (!trimmed.isEmpty()) {
					rows.add(trimmed.split(","));
				}
			}
			return rows;
		} catch (IOException exception) {
			throw new UncheckedIOException(exception);
		}
	}
}
