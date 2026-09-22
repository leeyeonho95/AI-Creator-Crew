package com.ssafy.aicc.evaluation.game;

import java.util.Optional;

/**
 * 판을 담아 두는 곳. 투표 세션과 같이 Redis TTL 이며, app 이 구현한다.
 *
 * <p><b>DB 에 안 넣는다.</b> 끝나지 않은 판은 남겨 둘 값이 없다 — 보상이 걸린 것은 판이 끝나는
 * 순간이고, 그때 {@code game_sessions} 한 줄을 만든다(2단계). 투표가 「첫 pick 에서만
 * play_sessions 를 만든다」고 한 것과 같은 이유다.
 */
public interface GameSessionStore {

	void save(GameSessionState state);

	Optional<GameSessionState> find(String gameId);

	/** 끝난 판을 치운다. TTL 을 기다리지 않는다. */
	void remove(String gameId);

	/**
	 * 채점 한 건을 전체 통계에 더한다. 프롬프트 게임의 「전체 정답률」이 여기서 나온다.
	 *
	 * <p>판과 달리 <b>사람을 가리지 않고 쌓인다.</b> 문제별 시도·정답 수 둘뿐이라 누가 뭘 틀렸는지는
	 * 남지 않는다. TTL 을 길게 잡되 영구 보관은 아니다 — 통계가 틀려도 게임이 안 깨진다.
	 */
	void recordAnswer(long answerArtworkId, boolean correct);

	/**
	 * 그 문제의 전체 정답률(0.0~1.0). 아직 아무도 안 푼 문제는 빈 값이다.
	 *
	 * <p>방금 채점한 것까지 센 뒤에 읽으므로 최소 한 건은 있다.
	 */
	Optional<Double> accuracyOf(long answerArtworkId);
}
