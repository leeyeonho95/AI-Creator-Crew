package com.ssafy.aicc.evaluation.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ssafy.aicc.evaluation.pairing.PlayMode;

class PlaySessionStateTest {

	private static final Instant NOW = Instant.parse("2026-09-15T01:00:00Z");

	@Test
	void roundTripsThroughHashIncludingNullableFields() {
		PlaySessionState state = new PlaySessionState(
				"sid-1", 7L, 3L, PlayMode.TOP, null, 2, 5, PlaySessionStatus.ACTIVE, NOW);

		Map<String, String> hash = state.toHash();
		assertThat(hash).containsEntry("targetPairs", "").doesNotContainKey("dbSessionId");

		assertThat(PlaySessionState.fromHash("sid-1", hash)).isEqualTo(state);

		PlaySessionState targeted = new PlaySessionState(
				"sid-2", 7L, 3L, PlayMode.RECENT, 10, 0, 0, PlaySessionStatus.COMPLETED, NOW);
		assertThat(PlaySessionState.fromHash("sid-2", targeted.toHash())).isEqualTo(targeted);
	}

	@Test
	void startCreatesActiveSessionWithUniqueIds() {
		Set<String> ids = new HashSet<>();
		for (int index = 0; index < 100; index++) {
			PlaySessionState state = PlaySessionState.start(1L, 2L, PlayMode.RECOMMENDED, 10, NOW);
			assertThat(state.isActive()).isTrue();
			assertThat(state.donePairs()).isZero();
			assertThat(state.issuedPairs()).isZero();
			assertThat(state.startedAt()).isEqualTo(NOW);
			ids.add(state.sessionId());
		}
		assertThat(ids).hasSize(100);
	}

	@Test
	void computesRemainingTarget() {
		assertThat(new PlaySessionState("s", 1, 2, PlayMode.RECOMMENDED, 10, 0, 7, PlaySessionStatus.ACTIVE, NOW)
				.remainingToIssue()).isEqualTo(3);
		assertThat(new PlaySessionState("s", 1, 2, PlayMode.RECOMMENDED, null, 0, 70, PlaySessionStatus.ACTIVE, NOW)
				.remainingToIssue()).isEqualTo(Integer.MAX_VALUE);
	}

	@Test
	void rejectsInvalidValues() {
		assertThatThrownBy(() -> new PlaySessionState(" ", 1, 2, PlayMode.RECOMMENDED, 10, 0, 0, PlaySessionStatus.ACTIVE, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new PlaySessionState("s", 1, 2, PlayMode.RECOMMENDED, 0, 0, 0, PlaySessionStatus.ACTIVE, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> PlaySessionState.fromHash("s", Map.of("userId", "1")))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void pairIdsAreUrlSafeAndUnique() {
		Set<String> ids = new HashSet<>();
		for (int index = 0; index < 1_000; index++) {
			String id = PairIdGenerator.next();
			assertThat(id).hasSize(PairIdGenerator.LENGTH).matches("[A-Za-z0-9_-]+");
			ids.add(id);
		}
		assertThat(ids).hasSize(1_000);
	}
}
