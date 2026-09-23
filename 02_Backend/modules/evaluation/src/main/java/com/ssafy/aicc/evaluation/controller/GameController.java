package com.ssafy.aicc.evaluation.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.error.BusinessException;
import com.ssafy.aicc.common.error.CommonErrorCode;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.dto.GameAnswerRequest;
import com.ssafy.aicc.evaluation.dto.GameStartResponse;
import com.ssafy.aicc.evaluation.dto.PromptAnswerResponse;
import com.ssafy.aicc.evaluation.dto.PromptQuizResponse;
import com.ssafy.aicc.evaluation.dto.RatingAnswerResponse;
import com.ssafy.aicc.evaluation.dto.RatingQuizResponse;
import com.ssafy.aicc.evaluation.game.GameAnswerResult;
import com.ssafy.aicc.evaluation.game.GameKind;
import com.ssafy.aicc.evaluation.game.GameQuizView;
import com.ssafy.aicc.evaluation.game.GameService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

/**
 * 안목 게임 API. SC-09 · SC-10
 *
 * <p><b>화면 계약을 따른다.</b> {@code docs/api-specification.md} 4.5 에는 세트를 한 번에 주는
 * {@code POST /api/games/sets} 가 적혀 있지만 구현된 적이 없고, 그대로 만들면 문항과 정답이
 * 한꺼번에 내려가 개발자 도구에서 다 보인다. 프론트는 문제를 하나씩 받아 하나씩 채점하는
 * 흐름으로 이미 짜여 있어 그쪽에 맞춘다. 명세 수정은 따로 올린다.
 *
 * <p>흐름 — {@code start} 로 판을 열고, {@code quiz} 로 지금 문제를 받고, {@code answer} 로
 * 채점한다. <b>결과 조회가 따로 없다</b> — 마지막 채점 응답의 {@code done} 이 곧 최종 성적이다.
 */
@Tag(name = "Game", description = "안목 게임 API")
@RestController
@RequestMapping("/api/game")
@Validated
public class GameController {

	/** 판 식별자는 UUID v4 다. 형식을 안 보면 Redis 키를 조합하는 값이 경로로 들어온다. */
	private static final String GAME_ID_PATTERN =
			"^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";

	private static final String KIND_PATTERN = "^(rating|prompt)$";

	private final GameService gameService;

	public GameController(GameService gameService) {
		this.gameService = gameService;
	}

	@Operation(summary = "판 열기 — 문제는 같이 주지 않는다")
	@PostMapping("/{kind}/start")
	public ApiResponse<GameStartResponse> start(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = KIND_PATTERN, message = "알 수 없는 게임입니다.") String kind
	) {
		return ApiResponse.of(GameStartResponse.from(
				gameService.start(GameKind.fromPath(kind), principal.userId())));
	}

	@Operation(summary = "지금 낼 문제 — 같은 커서를 다시 물으면 같은 문제가 온다")
	@GetMapping("/{kind}/{gameId}/quiz")
	public ApiResponse<Object> quiz(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = KIND_PATTERN, message = "알 수 없는 게임입니다.") String kind,
			@PathVariable @Pattern(regexp = GAME_ID_PATTERN, message = "게임 식별자 형식이 아닙니다.") String gameId
	) {
		GameKind gameKind = GameKind.fromPath(kind);
		GameQuizView view = gameService.quiz(gameKind, gameId, principal.userId());

		/* 두 게임은 응답 모양이 다르다. 한 record 에 몰아넣고 빈 칸을 null 로 두면 화면의 검사가
		   막는다 — 레이팅은 `works`, 프롬프트는 `choices`·`prompt` 를 반드시 요구한다 */
		return ApiResponse.of(gameKind == GameKind.RATING
				? RatingQuizResponse.from(view)
				: PromptQuizResponse.from(view));
	}

	@Operation(summary = "채점 — 마지막 문제의 응답이 곧 최종 성적이다")
	@PostMapping("/{kind}/{gameId}/answer")
	public ApiResponse<Object> answer(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@PathVariable @Pattern(regexp = KIND_PATTERN, message = "알 수 없는 게임입니다.") String kind,
			@PathVariable @Pattern(regexp = GAME_ID_PATTERN, message = "게임 식별자 형식이 아닙니다.") String gameId,
			@Valid @RequestBody GameAnswerRequest request
	) {
		GameKind gameKind = GameKind.fromPath(kind);
		GameAnswerResult result =
				gameService.answer(gameKind, gameId, principal.userId(), parseArtworkId(request.workId()));

		return ApiResponse.of(gameKind == GameKind.RATING
				? RatingAnswerResponse.from(result)
				: PromptAnswerResponse.from(result));
	}

	/** 화면은 작품 id 를 문자열로 들고 다닌다. 숫자가 아니면 보기에 있을 수 없는 값이다. */
	private static long parseArtworkId(String workId) {
		try {
			return Long.parseLong(workId);
		} catch (NumberFormatException e) {
			throw new BusinessException(CommonErrorCode.INVALID_REQUEST);
		}
	}
}
