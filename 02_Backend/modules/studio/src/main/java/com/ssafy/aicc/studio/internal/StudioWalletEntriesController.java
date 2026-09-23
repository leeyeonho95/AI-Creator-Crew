package com.ssafy.aicc.studio.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

/**
 * 토큰 내역의 Studio 몫 — 이미지 생성 차감(MSA 6단계, 상위 설계 §4.1 "각 거래의 소유 서비스가 확정 이벤트/조회 계약을
 * 제공"). Evaluation 의 {@code evaluation-wallet-entries} 와 같은 모양이다. 성공한 생성만 담고 금액은 음수(차감)다.
 * 소각 해시는 정산이 끝난 것만 있다. 토큰 내역 화면이 이 값을 어디서 모을지는 아직 정하지 않았다(작업 일지 막힘).
 *
 * <p>키는 메서드 안에서 본다. 키가 비면 모든 요청을 거절하되 기동은 막지 않는다.
 */
@RestController
@ConditionalOnProperty(prefix = "aicc.studio.wallet-entries.internal", name = "enabled", havingValue = "true")
class StudioWalletEntriesController {

	private static final Logger log = LoggerFactory.getLogger(StudioWalletEntriesController.class);

	private static final String FROM = """
			  FROM studio_generate_jobs job
			 WHERE job.user_id = :userId
			   AND job.status = 'SUCCEEDED'
			""";

	private final JdbcClient jdbc;
	private final byte[] expectedKey;

	StudioWalletEntriesController(JdbcClient jdbc, @Value("${AICC_SERVICE_INTERNAL_KEY:}") String key) {
		this.jdbc = jdbc;
		this.expectedKey = key == null || key.isBlank() ? null : key.getBytes(StandardCharsets.UTF_8);
		if (expectedKey == null) {
			log.warn("AICC_SERVICE_INTERNAL_KEY 가 없어 Studio 지갑 내역 내부 API 가 모든 요청을 거절한다");
		}
	}

	@GetMapping("/internal/v1/users/{userId}/studio-wallet-entries")
	ApiResponse<EntriesResponse> entries(
			@PathVariable("userId") long userId,
			@RequestParam(name = "page", defaultValue = "1") int page,
			@RequestParam(name = "size", defaultValue = "50") int size,
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String key
	) {
		if (expectedKey == null || key == null
				|| !MessageDigest.isEqual(expectedKey, key.getBytes(StandardCharsets.UTF_8))) {
			throw new BusinessException(CommonErrorCode.UNAUTHENTICATED);
		}
		if (userId <= 0 || page < 1 || size < 1 || size > 100) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		Totals totals = jdbc.sql("SELECT COALESCE(SUM(job.hold_amount), 0) AS spent, COUNT(*) AS total " + FROM)
				.param("userId", userId)
				.query((rs, row) -> new Totals(rs.getLong("spent"), rs.getLong("total")))
				.single();
		List<Entry> items = jdbc.sql("""
				SELECT 'studio-' || job.id AS entry_id,
				       -CAST(job.hold_amount AS bigint) AS amount,
				       COALESCE(job.completed_at, job.created_at) AS at,
				       job.settle_tx_hash
				""" + FROM + """
				 ORDER BY at DESC, job.id DESC
				 LIMIT :size OFFSET :offset
				""")
				.param("userId", userId)
				.param("size", size)
				.param("offset", ((long) page - 1L) * size)
				.query((rs, row) -> new Entry(rs.getString("entry_id"), "STUDIO_GENERATE", rs.getLong("amount"),
						rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getString("settle_tx_hash")))
				.list();
		return ApiResponse.of(new EntriesResponse(items, totals.spent(), totals.total(), page, size));
	}

	/** @param txHash 정산(소각)이 끝났으면 그 해시, 아니면 null */
	record Entry(String id, String reason, long amount, Instant at, String txHash) {
	}

	/** @param spent 성공한 생성의 차감 합(양수) */
	record EntriesResponse(List<Entry> entries, long spent, long total, int page, int size) {
	}

	private record Totals(long spent, long total) {
	}
}
