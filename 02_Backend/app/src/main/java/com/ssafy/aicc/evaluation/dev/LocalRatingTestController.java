package com.ssafy.aicc.evaluation.dev;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.evaluation.rating.EloParameters;
import com.ssafy.aicc.evaluation.rating.ExpectedScoreTable;
import com.ssafy.aicc.evaluation.rating.MatchOutcome;
import com.ssafy.aicc.evaluation.rating.RatingCalculator;
import com.ssafy.aicc.evaluation.rating.RatingState;
import com.ssafy.aicc.evaluation.rating.RatingTier;
import com.ssafy.aicc.evaluation.rating.RatingUpdate;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * local 프로필 전용 Rating 계산기 검증 도구. `/dev/auth-test`와 같은 목적으로, 계산기를 실제 빈으로 호출해
 * 파라미터·단일 경기·기대승률·연속 경기 결과를 눈으로 확인한다. 운영 프로필에는 등록되지 않는다.
 */
@Profile("local")
@Tag(name = "Local Rating Test", description = "local 프로필 전용 Rating 계산 검증 API")
@RestController
class LocalRatingTestController {

	private static final long MILLI_PER_POINT = 1_000L;

	private final RatingCalculator calculator;
	private final EloParameters parameters;
	private final ExpectedScoreTable table;

	LocalRatingTestController(RatingCalculator calculator, EloParameters parameters, ExpectedScoreTable table) {
		this.calculator = calculator;
		this.parameters = parameters;
		this.table = table;
	}

	@Operation(summary = "Rating 로컬 검증 페이지", hidden = true)
	@GetMapping(value = "/dev/rating-test", produces = MediaType.TEXT_HTML_VALUE)
	ResponseEntity<Resource> page() {
		return ResponseEntity.ok()
				.contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
				.cacheControl(CacheControl.noStore())
				.body(new ClassPathResource("rating-test/index.html"));
	}

	@Operation(summary = "현재 Elo 파라미터와 테이블 해시")
	@GetMapping("/dev/rating/parameters")
	ApiResponse<ParametersResponse> parameters() {
		return ApiResponse.of(new ParametersResponse(
				parameters.algorithmVersion(),
				parameters.initialRatingMilli(),
				parameters.newKFactorMilli(),
				parameters.establishedKFactorMilli(),
				parameters.establishedMatchCount(),
				parameters.maxDiffPoints(),
				parameters.floorMilli(),
				table.sha256(),
				table.size()
		));
	}

	@Operation(summary = "점수차에 대한 기대승률 조회")
	@GetMapping("/dev/rating/expected")
	ApiResponse<ExpectedResponse> expected(@RequestParam long diffPoints) {
		long clamped = Math.max(-parameters.maxDiffPoints(), Math.min(parameters.maxDiffPoints(), diffPoints));
		long ppm = table.expectedPpm(diffPoints);
		return ApiResponse.of(new ExpectedResponse(diffPoints, clamped, ppm, ppm / 10_000.0d));
	}

	@Operation(summary = "단일 경기 시뮬레이션")
	@PostMapping("/dev/rating/simulate")
	ApiResponse<SimulationResponse> simulate(@Valid @RequestBody SimulationRequest request) {
		RatingState winner = new RatingState(request.winnerRatingMilli(), request.winnerMatchCount());
		RatingState loser = new RatingState(request.loserRatingMilli(), request.loserMatchCount());
		MatchOutcome outcome = calculator.apply(winner, loser);
		long winnerDiff = pointDiff(winner.ratingMilli(), loser.ratingMilli());
		long loserDiff = pointDiff(loser.ratingMilli(), winner.ratingMilli());
		return ApiResponse.of(new SimulationResponse(
				side(outcome.winner(), winnerDiff),
				side(outcome.loser(), loserDiff),
				outcome.algorithmVersion()
		));
	}

	@Operation(summary = "연속 경기 재계산")
	@PostMapping("/dev/rating/replay")
	ApiResponse<ReplayResponse> replay(@Valid @RequestBody ReplayRequest request) {
		Map<String, RatingState> states = new LinkedHashMap<>();
		Map<String, long[]> winsLosses = new LinkedHashMap<>();
		for (ReplayMatch match : request.matches()) {
			String winnerId = match.winnerId().trim();
			String loserId = match.loserId().trim();
			if (winnerId.equals(loserId)) {
				throw new IllegalArgumentException("winnerId and loserId must differ: " + winnerId);
			}
			RatingState winner = states.getOrDefault(winnerId, initial());
			RatingState loser = states.getOrDefault(loserId, initial());
			MatchOutcome outcome = calculator.apply(winner, loser);
			states.put(winnerId, outcome.winner().after());
			states.put(loserId, outcome.loser().after());
			winsLosses.computeIfAbsent(winnerId, id -> new long[2])[0]++;
			winsLosses.computeIfAbsent(loserId, id -> new long[2])[1]++;
		}
		List<ReplayRow> rows = new ArrayList<>();
		states.forEach((id, state) -> {
			long[] wl = winsLosses.get(id);
			rows.add(new ReplayRow(id, state.ratingMilli(), points(state.ratingMilli()),
					RatingTier.ofMilli(state.ratingMilli()), state.matchCount(), wl[0], wl[1]));
		});
		rows.sort(Comparator.comparingLong(ReplayRow::ratingMilli).reversed().thenComparing(ReplayRow::workId));
		return ApiResponse.of(new ReplayResponse(request.matches().size(), rows, calculator.algorithmVersion()));
	}

	private RatingState initial() {
		return new RatingState(calculator.initialRatingMilli(), 0);
	}

	private Side side(RatingUpdate update, long diffPoints) {
		return new Side(
				update.ratingBeforeMilli(),
				update.ratingAfterMilli(),
				update.ratingDeltaMilli(),
				points(update.ratingBeforeMilli()),
				points(update.ratingAfterMilli()),
				RatingTier.ofMilli(update.ratingBeforeMilli()),
				RatingTier.ofMilli(update.ratingAfterMilli()),
				update.kFactorMilli(),
				update.matchCountBefore(),
				update.matchCountAfter(),
				diffPoints,
				table.expectedPpm(diffPoints)
		);
	}

	private static long points(long milli) {
		return milli / MILLI_PER_POINT;
	}

	private static long pointDiff(long selfMilli, long opponentMilli) {
		long raw = opponentMilli - selfMilli;
		long quotient = Math.abs(raw) / MILLI_PER_POINT;
		return raw < 0 ? -quotient : quotient;
	}

	record ParametersResponse(
			String algorithmVersion,
			long initialRatingMilli,
			long newKFactorMilli,
			long establishedKFactorMilli,
			long establishedMatchCount,
			int maxDiffPoints,
			long floorMilli,
			String expectedScoreTableSha256,
			int expectedScoreTableSize
	) {
	}

	record ExpectedResponse(long diffPoints, long clampedDiffPoints, long expectedPpm, double expectedPercent) {
	}

	record SimulationRequest(
			@Min(0) long winnerRatingMilli,
			@Min(0) @Max(1_000_000) long winnerMatchCount,
			@Min(0) long loserRatingMilli,
			@Min(0) @Max(1_000_000) long loserMatchCount
	) {
	}

	record Side(
			long ratingBeforeMilli,
			long ratingAfterMilli,
			long ratingDeltaMilli,
			long pointsBefore,
			long pointsAfter,
			RatingTier tierBefore,
			RatingTier tierAfter,
			long kFactorMilli,
			long matchCountBefore,
			long matchCountAfter,
			long diffPoints,
			long expectedPpm
	) {
	}

	record SimulationResponse(Side winner, Side loser, String algorithmVersion) {
	}

	record ReplayMatch(@NotBlank String winnerId, @NotBlank String loserId) {
	}

	record ReplayRequest(@NotEmpty @Size(max = 5_000) List<@Valid ReplayMatch> matches) {
	}

	record ReplayRow(
			String workId,
			long ratingMilli,
			long points,
			RatingTier tier,
			long matchCount,
			long wins,
			long losses
	) {
	}

	record ReplayResponse(int matchCount, List<ReplayRow> works, String algorithmVersion) {
	}
}
