package com.ssafy.aicc.evaluation.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.application.PlayFinishService;
import com.ssafy.aicc.evaluation.application.PlayService;
import com.ssafy.aicc.evaluation.application.VotePickCommand;
import com.ssafy.aicc.evaluation.application.VotePickResult;
import com.ssafy.aicc.evaluation.application.VotePickService;
import com.ssafy.aicc.evaluation.dto.PlayAvailabilityResponse;
import com.ssafy.aicc.evaluation.dto.PlayFinishResponse;
import com.ssafy.aicc.evaluation.dto.PlayNextResponse;
import com.ssafy.aicc.evaluation.dto.PlayPickRequest;
import com.ssafy.aicc.evaluation.dto.PlayPickResponse;
import com.ssafy.aicc.evaluation.dto.PlayStartRequest;
import com.ssafy.aicc.evaluation.dto.PlayStartResponse;
import com.ssafy.aicc.evaluation.dto.PlayTodayResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

/**
 * 투표 세션 업무 API(api.md 2절). 세션 식별자는 Redis의 `sessionId`이며 DB `play_sessions.session_key`와 같다.
 *
 * <p>응답에는 진행 중 블라인드 규칙(api.md 1절)을 어기는 값을 넣지 않는다. 창작자와 Rating은
 * `finish`의 결과 화면에서 처음 공개된다(VOT-12).
 */
@Tag(name = "Play", description = "투표 세션 API")
@RestController
@RequestMapping("/api/play")
@Validated
public class PlayController {

	/**
	 * 세션 식별자는 UUID v4다({@code PlaySessionState.start}). 형식을 검증하지 않으면 경로에
	 * `{sid}:queue` 같은 값을 넣어 Redis 키를 다른 타입으로 조합할 수 있고, Hash 연산이 LIST에 걸려
	 * WRONGTYPE이 500으로 새어 나간다.
	 */
	private static final String SESSION_ID_PATTERN =
			"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";

	private final PlayService playService;
	private final VotePickService votePickService;
	private final PlayFinishService playFinishService;

	public PlayController(
			PlayService playService,
			VotePickService votePickService,
			PlayFinishService playFinishService
	) {
		this.playService = playService;
		this.votePickService = votePickService;
		this.playFinishService = playFinishService;
	}

	@Operation(summary = "스타일별 투표 가능 여부")
	@GetMapping("/availability")
	public ApiResponse<List<PlayAvailabilityResponse>> availability(
			@AuthenticationPrincipal AuthenticatedPrincipal principal
	) {
		return ApiResponse.of(playService.availability(principal.userId()).stream()
				.map(PlayAvailabilityResponse::from)
				.toList());
	}

	@Operation(summary = "오늘의 투표 현황")
	@GetMapping("/today")
	public ApiResponse<PlayTodayResponse> today(@AuthenticationPrincipal AuthenticatedPrincipal principal) {
		return ApiResponse.of(PlayTodayResponse.from(playService.today(principal.userId())));
	}

	@Operation(summary = "비로그인 체험 — 세션도 Vote도 만들지 않는다")
	@GetMapping("/demo")
	public ApiResponse<PlayNextResponse> demo(@RequestParam(defaultValue = "3") int count) {
		return ApiResponse.of(PlayNextResponse.from(playService.demo(count)));
	}

	@Operation(summary = "투표 세션 시작")
	@PostMapping("/start")
	public ApiResponse<PlayStartResponse> start(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@Valid @RequestBody PlayStartRequest request
	) {
		return ApiResponse.of(PlayStartResponse.from(playService.start(
				principal.userId(), request.styleTagId(), request.mode(), request.targetPairs())));
	}

	@Operation(summary = "다음 비교 쌍 — 미소비 Pair 재사용 후 부족분 발급")
	@GetMapping("/{sessionId}/next")
	public ApiResponse<PlayNextResponse> next(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = SESSION_ID_PATTERN, message = "세션 식별자 형식이 아닙니다.") String sessionId,
			@RequestParam(defaultValue = "3") int count
	) {
		return ApiResponse.of(PlayNextResponse.from(playService.next(sessionId, principal.userId(), count)));
	}

	@Operation(summary = "선택 제출")
	@PostMapping("/{sessionId}/pick")
	public ApiResponse<PlayPickResponse> pick(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = SESSION_ID_PATTERN, message = "세션 식별자 형식이 아닙니다.") String sessionId,
			@Valid @RequestBody PlayPickRequest request
	) {
		VotePickResult result = votePickService.pick(new VotePickCommand(
				sessionId,
				principal.userId(),
				request.pairId(),
				request.winnerArtworkId(),
				request.elapsedMs()));
		return ApiResponse.of(new PlayPickResponse(result.donePairs()));
	}

	@Operation(summary = "세션 완료 — 결과와 고른 작품 공개")
	@PostMapping("/{sessionId}/finish")
	public ApiResponse<PlayFinishResponse> finish(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = SESSION_ID_PATTERN, message = "세션 식별자 형식이 아닙니다.") String sessionId
	) {
		return ApiResponse.of(PlayFinishResponse.from(
				playFinishService.finish(sessionId, principal.userId())));
	}
}
