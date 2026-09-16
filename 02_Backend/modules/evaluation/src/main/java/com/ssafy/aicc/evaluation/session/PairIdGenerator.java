package com.ssafy.aicc.evaluation.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * 1회용 Pair token 생성과 저장용 해시. 32바이트 난수를 패딩 없는 base64url로 인코딩하면 43자다.
 * DB에는 이 값의 SHA-256만 저장하므로(votes.pair_token_hash) 원문은 Redis와 클라이언트에만 존재한다.
 */
public final class PairIdGenerator {

	public static final int LENGTH = 43;

	/** 비로그인 체험(`GET /api/play/demo`)이 내려주는 Pair의 접두어. Redis에 저장하지 않는다. */
	public static final String DEMO_PREFIX = "demo-";

	private static final int RANDOM_BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();

	private PairIdGenerator() {
	}

	public static String next() {
		byte[] bytes = new byte[RANDOM_BYTES];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/** 체험용 Pair token. 세션이 없으므로 발급 기록도 남지 않는다. */
	public static String nextDemo() {
		return DEMO_PREFIX + next();
	}

	/**
	 * 체험용 Pair인지. 이 Pair는 Redis에 없어서 그냥 두면 {@code PAIR_EXPIRED}(410)가 되지만,
	 * api.md 2.5는 {@code INVALID_PAIR_SELECTION}(400)을 요구한다. 제출 진입에서 먼저 걸러야 한다.
	 */
	public static boolean isDemo(String pairId) {
		return pairId != null && pairId.startsWith(DEMO_PREFIX);
	}

	/**
	 * {@code votes.pair_token_hash}에 저장할 값. 소문자 hex 64자다.
	 * 재전송 멱등 판정은 원문 대신 이 값으로 조회한다.
	 */
	public static String hash(String pairId) {
		if (pairId == null || pairId.isBlank()) {
			throw new IllegalArgumentException("pairId must not be blank");
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(pairId.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available", exception);
		}
	}
}
