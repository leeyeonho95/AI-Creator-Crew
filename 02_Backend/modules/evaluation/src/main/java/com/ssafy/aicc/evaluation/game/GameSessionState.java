package com.ssafy.aicc.evaluation.game;

import java.util.List;

/**
 * 한 판. <b>커서는 서버가 쥔다.</b>
 *
 * <p>화면은 몇 번째 문제인지 보내지 않는다 — 보내게 하면 답을 아는 문제로 되돌아가 다시 벌 수
 * 있다. 그래서 {@code cursor} 가 여기 있고, 채점이 끝나야 한 칸 움직인다.
 *
 * <p>값을 바꾸지 않는다. 채점할 때마다 새 상태를 만들어 저장한다 — 판이 여러 요청에 걸쳐
 * 저장소를 오가므로, 제자리에서 고치면 저장을 빠뜨린 자리가 조용히 생긴다.
 *
 * @param gameId   판 식별자. UUID v4
 * @param kind     게임 종류
 * @param userId   판 주인. 남의 판을 채점하지 못하게 매 요청에서 견준다
 * @param items    문제 전부. 판을 열 때 정해지고 바뀌지 않는다
 * @param cursor   다음에 낼 문제 번호(0부터). {@code items.size()} 와 같으면 끝난 판이다
 * @param correct  지금까지 맞힌 수
 * @param streak   연속 정답. 레이팅 게임 화면이 보여준다
 * @param earned   이번 판에서 번 토큰 누계
 */
public record GameSessionState(
		String gameId,
		GameKind kind,
		long userId,
		List<GameQuizItem> items,
		int cursor,
		int correct,
		int streak,
		int earned
) {

	public GameSessionState {
		if (gameId == null || gameId.isBlank()) {
			throw new IllegalArgumentException("gameId must not be blank");
		}
		if (items == null || items.isEmpty()) {
			throw new IllegalArgumentException("items must not be empty");
		}
		if (cursor < 0 || cursor > items.size()) {
			throw new IllegalArgumentException("cursor out of range: " + cursor);
		}
		items = List.copyOf(items);
	}

	public static GameSessionState start(String gameId, GameKind kind, long userId, List<GameQuizItem> items) {
		return new GameSessionState(gameId, kind, userId, items, 0, 0, 0, 0);
	}

	public int total() {
		return items.size();
	}

	public boolean finished() {
		return cursor >= items.size();
	}

	/** 지금 낼 문제. 끝난 판이면 null 이다. */
	public GameQuizItem current() {
		return finished() ? null : items.get(cursor);
	}

	/**
	 * 채점하고 한 칸 나아간 상태. <b>틀리면 연속 정답이 끊긴다.</b>
	 *
	 * @param correctAnswer 이번 문제를 맞혔나
	 * @param reward        맞혔을 때 더할 토큰. 틀렸으면 0 을 넣는다
	 */
	public GameSessionState advance(boolean correctAnswer, int reward) {
		return new GameSessionState(
				gameId,
				kind,
				userId,
				items,
				cursor + 1,
				correctAnswer ? correct + 1 : correct,
				correctAnswer ? streak + 1 : 0,
				earned + reward);
	}
}
