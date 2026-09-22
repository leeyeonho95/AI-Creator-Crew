package com.ssafy.aicc.evaluation.game;

/**
 * 레이팅 게임의 난이도와 보상. 두 작품의 레이팅 차이로 정해진다.
 *
 * <p><b>경계와 보상은 화면과 한 벌이다.</b> 프론트가 난이도 이름을 그대로 받아 「쉬움 2T」처럼
 * 보여주므로, 여기를 바꾸면 화면에 적힌 숫자가 거짓말이 된다
 * ({@code 01_Frontend/src/mocks/fixtures.ts} 의 {@code difficultyOf}).
 *
 * <p>차이가 작을수록 어렵고 많이 준다 — 1200 대 1190 을 맞히는 것이 1800 대 1000 을 맞히는 것보다
 * 어렵다.
 */
public enum GameDifficulty {
	EASY(2),
	NORMAL(5),
	HARD(9);

	/** 쉬움으로 보는 최소 점수차. */
	public static final long EASY_GAP_POINTS = 600L;
	/** 보통으로 보는 최소 점수차. */
	public static final long NORMAL_GAP_POINTS = 200L;

	private final int reward;

	GameDifficulty(int reward) {
		this.reward = reward;
	}

	/** 맞혔을 때 주는 토큰. */
	public int reward() {
		return reward;
	}

	/** 화면이 쓰는 표기. 소문자다. */
	public String label() {
		return name().toLowerCase();
	}

	/**
	 * @param gapPoints 두 작품의 레이팅 차이(점수 단위, 음수가 아니다)
	 */
	public static GameDifficulty fromGapPoints(long gapPoints) {
		if (gapPoints < 0) {
			throw new IllegalArgumentException("gapPoints must not be negative");
		}
		if (gapPoints >= EASY_GAP_POINTS) {
			return EASY;
		}
		if (gapPoints >= NORMAL_GAP_POINTS) {
			return NORMAL;
		}
		return HARD;
	}
}
