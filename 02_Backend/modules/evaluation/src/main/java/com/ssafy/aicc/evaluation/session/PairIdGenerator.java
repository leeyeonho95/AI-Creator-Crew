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
	private static final int RANDOM_BYTES = 32;
	private static final SecureRandom RANDOM = new SecureRandom();

	private PairIdGenerator() {
	}

	public static String next() {
		byte[] bytes = new byte[RANDOM_BYTES];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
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
