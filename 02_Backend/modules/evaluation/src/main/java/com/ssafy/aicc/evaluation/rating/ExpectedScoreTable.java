package com.ssafy.aicc.evaluation.rating;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 기대승률 룩업테이블. 점수차 d(상대 − 자신, 점수 단위)에 대한 기대승률을 백만분율(ppm) 정수로 갖는다.
 *
 * <p>런타임에 {@code Math.pow}로 만들지 않고 저장소에 커밋된 CSV를 읽는다. 부동소수점 구현 차이가
 * 결과에 들어오는 것을 막기 위해서다(기술 스펙 4-2). 해시는 파일 바이트가 아니라 파싱된 값의 정규
 * 직렬화({@code "d,ppm\n"} 반복, LF)로 계산한다. Windows의 CRLF 체크아웃이 해시를 바꾸지 않게 하려는 것이다.
 */
public final class ExpectedScoreTable {

	public static final String V1_RESOURCE = "rating/elo-expected-ppm-v1.csv";
	public static final long SCALE_PPM = 1_000_000L;

	private final int maxDiffPoints;
	private final long[] ppmByIndex;
	private final String sha256;

	private ExpectedScoreTable(int maxDiffPoints, long[] ppmByIndex) {
		this.maxDiffPoints = maxDiffPoints;
		this.ppmByIndex = ppmByIndex;
		this.sha256 = digest(maxDiffPoints, ppmByIndex);
	}

	/**
	 * classpath CSV에서 읽는다. 첫 줄은 헤더, 이후 {@code diff_points,expected_ppm} 행이
	 * {@code -maxDiffPoints}부터 {@code +maxDiffPoints}까지 빠짐없이 오름차순으로 있어야 한다.
	 */
	public static ExpectedScoreTable load(String resource, int maxDiffPoints) {
		InputStream stream = ExpectedScoreTable.class.getClassLoader().getResourceAsStream(resource);
		if (stream == null) {
			throw new IllegalStateException("Expected score table resource not found: " + resource);
		}
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
			return parse(reader, maxDiffPoints);
		} catch (IOException exception) {
			throw new UncheckedIOException("Failed to read expected score table: " + resource, exception);
		}
	}

	/** 인덱스 0이 {@code -maxDiffPoints}인 값 배열로 만든다. 테스트와 생성기가 쓴다. */
	public static ExpectedScoreTable of(long[] ppmByIndex, int maxDiffPoints) {
		if (ppmByIndex == null || ppmByIndex.length != expectedSize(maxDiffPoints)) {
			throw new IllegalArgumentException("table must have " + expectedSize(maxDiffPoints) + " entries");
		}
		for (long ppm : ppmByIndex) {
			if (ppm < 0 || ppm > SCALE_PPM) {
				throw new IllegalArgumentException("ppm must be within [0, 1000000]");
			}
		}
		return new ExpectedScoreTable(maxDiffPoints, ppmByIndex.clone());
	}

	/**
	 * 점수차에 대한 기대승률(ppm). 범위를 벗어난 차이는 양 끝 값으로 포화한다.
	 *
	 * @param diffPoints 상대 Rating − 자신 Rating (점수 단위, 0 방향 절단 완료)
	 */
	public long expectedPpm(long diffPoints) {
		long clamped = Math.max(-maxDiffPoints, Math.min(maxDiffPoints, diffPoints));
		return ppmByIndex[(int) (clamped + maxDiffPoints)];
	}

	public int maxDiffPoints() {
		return maxDiffPoints;
	}

	public int size() {
		return ppmByIndex.length;
	}

	/** 정규 직렬화의 SHA-256 hex. {@link EloParameters#expectedScoreTableSha256()}와 대조한다. */
	public String sha256() {
		return sha256;
	}

	/** 해시 계산에 쓰는 정규 직렬화. 검증 스크립트가 같은 문자열을 만들 수 있게 공개한다. */
	public String canonicalSerialization() {
		return serialize(maxDiffPoints, ppmByIndex);
	}

	private static ExpectedScoreTable parse(BufferedReader reader, int maxDiffPoints) throws IOException {
		long[] values = new long[expectedSize(maxDiffPoints)];
		String header = reader.readLine();
		if (header == null || !header.trim().equals("diff_points,expected_ppm")) {
			throw new IllegalStateException("Unexpected table header: " + header);
		}
		int expectedDiff = -maxDiffPoints;
		String line;
		while ((line = reader.readLine()) != null) {
			String trimmed = line.trim();
			if (trimmed.isEmpty()) {
				continue;
			}
			int comma = trimmed.indexOf(',');
			if (comma < 1) {
				throw new IllegalStateException("Malformed table row: " + trimmed);
			}
			int diff = Integer.parseInt(trimmed.substring(0, comma));
			long ppm = Long.parseLong(trimmed.substring(comma + 1));
			if (diff != expectedDiff) {
				throw new IllegalStateException("Table rows must be contiguous; expected " + expectedDiff + " but was " + diff);
			}
			values[diff + maxDiffPoints] = ppm;
			expectedDiff++;
		}
		if (expectedDiff != maxDiffPoints + 1) {
			throw new IllegalStateException("Table ended early at diff " + (expectedDiff - 1));
		}
		return of(values, maxDiffPoints);
	}

	private static int expectedSize(int maxDiffPoints) {
		return maxDiffPoints * 2 + 1;
	}

	private static String serialize(int maxDiffPoints, long[] values) {
		StringBuilder builder = new StringBuilder(values.length * 14);
		for (int index = 0; index < values.length; index++) {
			builder.append(index - maxDiffPoints).append(',').append(values[index]).append('\n');
		}
		return builder.toString();
	}

	private static String digest(int maxDiffPoints, long[] values) {
		try {
			MessageDigest sha = MessageDigest.getInstance("SHA-256");
			byte[] hash = sha.digest(serialize(maxDiffPoints, values).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
