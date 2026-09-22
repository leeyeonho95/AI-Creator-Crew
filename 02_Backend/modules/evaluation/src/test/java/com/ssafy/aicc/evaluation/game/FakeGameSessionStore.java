package com.ssafy.aicc.evaluation.game;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Redis 대신 쓰는 가짜 저장소. 전체 정답률 집계도 그대로 흉내 낸다. */
class FakeGameSessionStore implements GameSessionStore {

	private final Map<String, GameSessionState> sessions = new HashMap<>();
	private final Map<Long, long[]> stats = new HashMap<>();

	@Override
	public void save(GameSessionState state) {
		sessions.put(state.gameId(), state);
	}

	@Override
	public Optional<GameSessionState> find(String gameId) {
		return Optional.ofNullable(sessions.get(gameId));
	}

	@Override
	public void remove(String gameId) {
		sessions.remove(gameId);
	}

	@Override
	public void recordAnswer(long answerArtworkId, boolean correct) {
		long[] counts = stats.computeIfAbsent(answerArtworkId, id -> new long[2]);
		counts[0]++;
		if (correct) {
			counts[1]++;
		}
	}

	@Override
	public Optional<Double> accuracyOf(long answerArtworkId) {
		long[] counts = stats.get(answerArtworkId);
		if (counts == null || counts[0] == 0) {
			return Optional.empty();
		}
		return Optional.of((double) counts[1] / counts[0]);
	}

	boolean has(String gameId) {
		return sessions.containsKey(gameId);
	}
}
