package com.ssafy.aicc.evaluation.application;

/**
 * 투표 제출 결과.
 *
 * @param donePairs  이 세션에 저장된 투표 수. `play_sessions.completed_pairs`가 정본이다
 * @param idempotent 같은 Pair의 재전송이라 새로 저장하지 않고 기존 결과를 돌려준 경우 true.
 *                   이때 {@code winner}와 {@code loser}는 null이다
 */
public record VotePickResult(
		long voteId,
		int donePairs,
		boolean idempotent,
		RatingChange winner,
		RatingChange loser
) {

	static VotePickResult recorded(long voteId, int donePairs, RatingChange winner, RatingChange loser) {
		return new VotePickResult(voteId, donePairs, false, winner, loser);
	}

	static VotePickResult alreadyRecorded(long voteId, int donePairs) {
		return new VotePickResult(voteId, donePairs, true, null, null);
	}
}
