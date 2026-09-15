package com.ssafy.aicc.evaluation.session;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * 1회용 Pair token 생성기. 32바이트 난수를 패딩 없는 base64url로 인코딩하면 43자다.
 * DB에는 이 값의 SHA-256만 저장하므로(votes.pair_token_hash) 원문은 Redis와 클라이언트에만 존재한다.
 */
public final class PairIdGenerator {

	public static final int LENGTH = 43;
	private static final int RANDOM_BYTES = 32;

	private final SecureRandom random;

	public PairIdGenerator() {
		this(new SecureRandom());
	}

	public PairIdGenerator(SecureRandom random) {
		if (random == null) {
			throw new IllegalArgumentException("random must not be null");
		}
		this.random = random;
	}

	public String next() {
		byte[] bytes = new byte[RANDOM_BYTES];
		random.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}
}
