package com.ssafy.aicc.evaluation.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;

/** Evaluation 소유의 투표·게임 보상 기록만 조회한다. 거래 확정 여부와 해시는 Blockchain 소유다. */
@RestController
@ConditionalOnProperty(prefix = "aicc.evaluation.wallet-entries.internal", name = "enabled", havingValue = "true")
class EvaluationWalletEntriesController {
	private static final String ENTRIES = """
			WITH entries AS (
			    SELECT 'vote-' || session.id AS entry_id, 'VOTE_SESSION' AS reason,
			           CAST(session.completed_pairs AS bigint) * 2 AS amount,
			           COALESCE(session.finished_at, session.created_at) AS at,
			           'reward:session:' || session.reward_claim_id AS request_id
			      FROM play_sessions session
			     WHERE session.user_id = :userId
			       AND session.reward_claim_id IS NOT NULL
			       AND session.completed_pairs > 0
			       -- 제재 보류·지갑 없음·비활성·실패 청구는 받은 토큰이 아니다(결정 #33)
			       AND session.reward_status IN ('PENDING', 'DELIVERED')
			    UNION ALL
			    SELECT 'game-' || game.id, 'GAME', CAST(game.earned_tokens AS bigint),
			           game.finished_at, 'reward:game:' || game.reward_claim_id
			      FROM game_sessions game
			     WHERE game.user_id = :userId
			       AND game.reward_claim_id IS NOT NULL
			       AND game.earned_tokens > 0
			       AND game.reward_status IN ('PENDING', 'DELIVERED')
			)
			""";

	private final JdbcClient jdbc;
	private final byte[] expectedKey;

	EvaluationWalletEntriesController(JdbcClient jdbc, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		if (key == null || key.isBlank()) {
			throw new IllegalStateException("AICC_SERVICE_INTERNAL_KEY is required for evaluation wallet entries");
		}
		this.jdbc = jdbc;
		this.expectedKey = key.getBytes(StandardCharsets.UTF_8);
	}

	@GetMapping("/internal/v1/users/{userId}/evaluation-wallet-entries")
	ApiResponse<EntriesResponse> entries(
			@PathVariable long userId,
			@RequestParam(required = false) String reason,
			@RequestParam(defaultValue = "1") int page,
			@RequestParam(defaultValue = "50") int size,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (key == null || !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		if (userId <= 0 || page < 1 || size < 1 || size > 100 ||
				(reason != null && !reason.equals("VOTE_SESSION") && !reason.equals("GAME"))) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		long offset = ((long) page - 1L) * size;
		Totals totals = jdbc.sql(ENTRIES + """
				SELECT COALESCE(SUM(amount), 0) AS earned,
				       COUNT(*) FILTER (WHERE CAST(:reason AS varchar) IS NULL
				                        OR reason = CAST(:reason AS varchar)) AS total
				  FROM entries
				""").param("userId", userId).param("reason", reason)
				.query((rs, row) -> new Totals(rs.getLong("earned"), rs.getLong("total"))).single();
		List<Entry> items = jdbc.sql(ENTRIES + """
				SELECT entry_id, reason, amount, at, request_id
				  FROM entries
				 WHERE CAST(:reason AS varchar) IS NULL OR reason = CAST(:reason AS varchar)
				 ORDER BY at DESC, entry_id DESC
				 LIMIT :size OFFSET :offset
				""").param("userId", userId).param("reason", reason)
				.param("size", size).param("offset", offset)
				.query((rs, row) -> new Entry(
					rs.getString("entry_id"), rs.getString("reason"), rs.getLong("amount"),
					rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getString("request_id"))).list();
		return ApiResponse.of(new EntriesResponse(items, totals.earned(), totals.total(), page, size));
	}

	record Entry(String id, String reason, long amount, Instant at, String requestId) {
	}

	record EntriesResponse(List<Entry> entries, long earned, long total, int page, int size) {
	}

	private record Totals(long earned, long total) {
	}
}
