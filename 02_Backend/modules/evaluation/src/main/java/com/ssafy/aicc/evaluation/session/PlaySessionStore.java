package com.ssafy.aicc.evaluation.session;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.ssafy.aicc.evaluation.pairing.DrawnPair;

/**
 * 투표 세션과 미소비 Pair의 임시 저장소 포트. 권위 있는 값은 두지 않는다.
 * 유실되면 진행 중 세션만 사라지고 이미 저장된 Vote에는 영향이 없다.
 *
 * <p>구현은 예외 대신 결과 코드를 돌려주고, 서비스가 코드를 업무 오류로 해석한다.
 */
public interface PlaySessionStore {

	/** 새 세션을 저장한다. 같은 ID가 이미 있으면 덮어쓴다(UUID라 실제로는 발생하지 않는다). */
	void create(PlaySessionState state);

	Optional<PlaySessionState> find(String sessionId);

	/**
	 * 추첨된 Pair를 발급한다. 목표 수와 큐 상한 안에서 앞에서부터 가능한 만큼만 발급하며,
	 * 실제 발급된 Pair 목록을 돌려준다.
	 */
	IssueResult issue(String sessionId, List<DrawnPair> pairs);

	/** 큐 앞에서부터 미소비 Pair를 최대 {@code count}개 읽는다. 새로고침 복원이 이것이다. */
	List<IssuedPair> peek(String sessionId, int count);

	/**
	 * 발급된 Pair 하나를 ID로 찾는다. 어느 세션의 것인지 함께 돌려주므로 호출자가 세션 불일치를
	 * "없음"과 구분해 다른 오류로 바꿀 수 있다.
	 */
	Optional<StoredPair> findPair(String pairId);

	/** 이 세션에 이미 노출된 작품 ID. 추첨 시 후보에서 뺀다. */
	Set<Long> shownArtworkIds(String sessionId);

	/**
	 * 보여 줄 수 없게 된 Pair를 버린다. 큐에서 빼고 Pair Hash도 지우므로 다시 나오지도, 제출되지도 않는다.
	 * 투표가 아니므로 {@code donePairs}는 건드리지 않는다. 멱등이다.
	 */
	void discard(String sessionId, String pairId);

	/** Pair를 정확히 한 번 소비한다. */
	ConsumeResult consume(String sessionId, String pairId);

	/** 세션을 완료하고 미소비 Pair를 버린다. 멱등이다. TTL 연장은 issue·consume이 함께 처리한다. */
	CompleteResult complete(String sessionId);

	/** Redis에 남아 있는 Pair와 그 소유 세션. */
	record StoredPair(String sessionId, IssuedPair pair) {

		public StoredPair {
			if (sessionId == null || sessionId.isBlank()) {
				throw new IllegalArgumentException("sessionId must not be blank");
			}
			if (pair == null) {
				throw new IllegalArgumentException("pair must not be null");
			}
		}

		public boolean belongsTo(String otherSessionId) {
			return sessionId.equals(otherSessionId);
		}
	}

	enum IssueStatus {
		ISSUED, SESSION_NOT_FOUND, SESSION_COMPLETED, TARGET_REACHED, QUEUE_FULL;

		static IssueStatus fromCode(long code) {
			if (code >= 1) {
				return ISSUED;
			}
			if (code == 0) {
				return QUEUE_FULL;
			}
			return switch ((int) code) {
				case -2 -> SESSION_NOT_FOUND;
				case -3 -> SESSION_COMPLETED;
				case -4 -> TARGET_REACHED;
				default -> throw new IllegalStateException("unknown issue code " + code);
			};
		}
	}

	record IssueResult(IssueStatus status, List<IssuedPair> issued) {

		public IssueResult {
			issued = issued == null ? List.of() : List.copyOf(issued);
		}

		public static IssueResult failed(IssueStatus status) {
			return new IssueResult(status, List.of());
		}
	}

	enum ConsumeResult {
		CONSUMED, PAIR_NOT_FOUND, SESSION_MISMATCH, SESSION_NOT_FOUND, SESSION_COMPLETED;

		static ConsumeResult fromCode(long code) {
			return switch ((int) code) {
				case 1 -> CONSUMED;
				case 0 -> PAIR_NOT_FOUND;
				case -1 -> SESSION_MISMATCH;
				case -2 -> SESSION_NOT_FOUND;
				case -3 -> SESSION_COMPLETED;
				default -> throw new IllegalStateException("unknown consume code " + code);
			};
		}
	}

	enum CompleteResult {
		COMPLETED, ALREADY_COMPLETED, SESSION_NOT_FOUND;

		static CompleteResult fromCode(long code) {
			return switch ((int) code) {
				case 1 -> COMPLETED;
				case 0 -> ALREADY_COMPLETED;
				case -2 -> SESSION_NOT_FOUND;
				default -> throw new IllegalStateException("unknown complete code " + code);
			};
		}
	}
}
