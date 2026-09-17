package com.ssafy.aicc.evaluation.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ssafy.aicc.common.api.ApiResponse;
import com.ssafy.aicc.common.api.CursorPageResponse;
import com.ssafy.aicc.common.security.AuthenticatedPrincipal;
import com.ssafy.aicc.evaluation.application.RankedCreator;
import com.ssafy.aicc.evaluation.application.RankedWork;
import com.ssafy.aicc.evaluation.application.RankingPage;
import com.ssafy.aicc.evaluation.application.RankingQueryService;
import com.ssafy.aicc.evaluation.dto.MyRankingResponse;
import com.ssafy.aicc.evaluation.dto.RankedCreatorResponse;
import com.ssafy.aicc.evaluation.dto.RankedWorkResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 스타일별 랭킹 조회(api.md 3.2~3.4). 경기 20회 이상만 목록에 오른다(RTG-04).
 *
 * <p>`/works`와 `/creators`는 공개이고 `/me`만 로그인이 필요하다. Security의 GET 공개 목록에
 * `/api/rankings/**`가 있어 `/me`도 함께 열려 있었고, 그대로 두면 인증 주체가 null이 되어 500이 나간다.
 * 그래서 `/me`를 공개 목록보다 앞에서 `authenticated()`로 잡는다.
 */
@Tag(name = "Ranking", description = "랭킹 조회 API")
@RestController
@RequestMapping("/api/rankings")
public class RankingController {

	private final RankingQueryService rankingQueryService;

	public RankingController(RankingQueryService rankingQueryService) {
		this.rankingQueryService = rankingQueryService;
	}

	@Operation(summary = "스타일별 작품 랭킹")
	@GetMapping("/works")
	public ApiResponse<CursorPageResponse<RankedWorkResponse>> works(
			@RequestParam long style,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		RankingPage<RankedWork> page = rankingQueryService.works(style, cursor, limit);
		List<RankedWorkResponse> items = page.items().stream().map(RankedWorkResponse::from).toList();
		return ApiResponse.of(
				CursorPageResponse.withTotal(items, page.nextCursor(), page.hasNext(), page.total()));
	}

	@Operation(summary = "스타일별 창작자 랭킹")
	@GetMapping("/creators")
	public ApiResponse<CursorPageResponse<RankedCreatorResponse>> creators(
			@RequestParam long style,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit
	) {
		RankingPage<RankedCreator> page = rankingQueryService.creators(style, cursor, limit);
		List<RankedCreatorResponse> items = page.items().stream().map(RankedCreatorResponse::from).toList();
		return ApiResponse.of(
				CursorPageResponse.withTotal(items, page.nextCursor(), page.hasNext(), page.total()));
	}

	@Operation(summary = "내 랭킹 위치와 남은 경기 수")
	@GetMapping("/me")
	public ApiResponse<MyRankingResponse> me(
			@AuthenticationPrincipal AuthenticatedPrincipal principal,
			@RequestParam long style
	) {
		return ApiResponse.of(MyRankingResponse.from(
				rankingQueryService.me(style, principal.userId())));
	}
}
