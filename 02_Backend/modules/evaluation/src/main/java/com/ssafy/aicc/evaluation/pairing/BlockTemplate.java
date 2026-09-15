package com.ssafy.aicc.evaluation.pairing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * 10쌍 블록의 격차 구간 배열. NEAR 7, MID 2, FAR 1이며 FAR는 3~9번째(0 기반 2~8) 중 한 곳이다.
 *
 * <p>배열은 {@code (sessionId, blockIndex)}의 SHA-256을 시드로 셔플하므로 저장하지 않아도 같은 세션의
 * 같은 위치는 항상 같은 구간이 나온다. 새로고침 복원 뒤에도 분포가 유지되고, 세션마다 배열이 달라
 * 골드 스탠다드 위치가 학습되지 않는다.
 */
public final class BlockTemplate {

	public static final int BLOCK_SIZE = 10;
	static final int NEAR_COUNT = 7;
	static final int MID_COUNT = 2;
	/** FAR가 놓일 수 있는 0 기반 위치 범위. 1번째는 워밍업, 10번째는 마지막이라 제외한다. */
	static final int FAR_MIN_INDEX = 2;
	static final int FAR_MAX_INDEX = 8;

	private final GapBand[] bands;

	private BlockTemplate(GapBand[] bands) {
		this.bands = bands;
	}

	public static BlockTemplate forBlock(String sessionId, int blockIndex) {
		if (sessionId == null || sessionId.isBlank()) {
			throw new IllegalArgumentException("sessionId must not be blank");
		}
		if (blockIndex < 0) {
			throw new IllegalArgumentException("blockIndex must not be negative");
		}
		Random random = new Random(seed(sessionId, blockIndex));

		List<GapBand> others = new ArrayList<>(BLOCK_SIZE - 1);
		for (int index = 0; index < NEAR_COUNT; index++) {
			others.add(GapBand.NEAR);
		}
		for (int index = 0; index < MID_COUNT; index++) {
			others.add(GapBand.MID);
		}
		Collections.shuffle(others, random);

		int farIndex = FAR_MIN_INDEX + random.nextInt(FAR_MAX_INDEX - FAR_MIN_INDEX + 1);
		GapBand[] bands = new GapBand[BLOCK_SIZE];
		int cursor = 0;
		for (int index = 0; index < BLOCK_SIZE; index++) {
			bands[index] = index == farIndex ? GapBand.FAR : others.get(cursor++);
		}
		return new BlockTemplate(bands);
	}

	/** 세션 누계 위치에 해당하는 템플릿 구간. */
	public static GapBand bandAtPosition(String sessionId, int position) {
		if (position < 0) {
			throw new IllegalArgumentException("position must not be negative");
		}
		return forBlock(sessionId, position / BLOCK_SIZE).bandAt(position % BLOCK_SIZE);
	}

	public GapBand bandAt(int indexInBlock) {
		if (indexInBlock < 0 || indexInBlock >= BLOCK_SIZE) {
			throw new IllegalArgumentException("indexInBlock must be within [0, " + BLOCK_SIZE + ")");
		}
		return bands[indexInBlock];
	}

	public int farIndex() {
		for (int index = 0; index < BLOCK_SIZE; index++) {
			if (bands[index] == GapBand.FAR) {
				return index;
			}
		}
		throw new IllegalStateException("template has no FAR slot");
	}

	public List<GapBand> bands() {
		return List.of(bands);
	}

	private static long seed(String sessionId, int blockIndex) {
		try {
			MessageDigest sha = MessageDigest.getInstance("SHA-256");
			byte[] digest = sha.digest((sessionId + ":" + blockIndex).getBytes(StandardCharsets.UTF_8));
			long seed = 0L;
			for (int index = 0; index < Long.BYTES; index++) {
				seed = (seed << 8) | (digest[index] & 0xFFL);
			}
			return seed;
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
